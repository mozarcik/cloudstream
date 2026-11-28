package com.lagradost.cloudstream3.tv.presentation.screens.player

import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.tv.presentation.screens.player.catalog.PlayerLastSourceStore
import com.lagradost.cloudstream3.tv.presentation.screens.player.catalog.toPreferredLink
import com.lagradost.cloudstream3.tv.presentation.screens.player.panels.TvPlayerPlaybackErrorDetails
import com.lagradost.cloudstream3.tv.presentation.screens.player.panels.TvPlayerPanelEffect
import com.lagradost.cloudstream3.tv.presentation.screens.player.panels.TvPlayerSidePanel
import com.lagradost.cloudstream3.tv.presentation.screens.player.panels.TvPlayerSourceState
import com.lagradost.cloudstream3.tv.presentation.screens.player.panels.TvPlayerSourceStatus
import com.lagradost.cloudstream3.tv.presentation.screens.player.core.subtitleSyncDebugLog
import com.lagradost.cloudstream3.tv.presentation.screens.player.runtime.PlayerEmbeddedSubtitleSnapshot

internal fun onPlaybackProgress(
    context: PlayerScreenCoordinatorContext,
    positionMs: Long,
    durationMs: Long,
) {
    context.core.playbackProgressState.onPlaybackProgress(
        positionMs = positionMs,
        durationMs = durationMs,
    )
    maybePrefetchNextEpisode(
        context = context,
        positionMs = positionMs,
        durationMs = durationMs,
    )
    onSkipProgress(
        context = context,
        positionMs = positionMs,
        durationMs = durationMs,
    )
}

internal fun onPlaybackStopped(
    context: PlayerScreenCoordinatorContext,
    positionMs: Long,
    durationMs: Long,
) {
    recordPlayerExit(
        context = context,
        positionMs = positionMs,
        durationMs = durationMs,
    )
    context.core.playbackProgressState.onPlaybackStopped(
        positionMs = positionMs,
        durationMs = durationMs,
    )
}

internal fun selectSource(
    context: PlayerScreenCoordinatorContext,
    index: Int,
    forceReloadCurrent: Boolean = false,
) {
    if (!context.catalog.hasFinalized) return
    val selectedLink = context.catalog.store.linkAt(index) ?: return

    if (!forceReloadCurrent && index == context.catalog.store.currentLinkIndex) {
        closePanel(context)
        return
    }

    context.catalog.store.updateSourceState(
        url = selectedLink.url,
        state = TvPlayerSourceState(status = TvPlayerSourceStatus.Loading),
    )
    context.panels.stateHolder.onSourceChanged(selectedLink)
    context.panels.subtitleEncodingController.resetNavigation()
    context.panels.onlineSubtitlesController.resetNavigation()
    context.catalog.store.setCurrentLinkIndex(index)
    postReadyState(
        context = context,
        link = selectedLink,
        currentIndex = index,
    )
}

internal fun retrySource(
    context: PlayerScreenCoordinatorContext,
    index: Int,
) {
    if (!context.catalog.hasFinalized) return
    selectSource(
        context = context,
        index = index,
        forceReloadCurrent = true,
    )
}

internal fun onPlaybackReady(context: PlayerScreenCoordinatorContext) {
    if (!context.catalog.hasFinalized) return
    context.core.playbackProgressState.setPersistenceEnabled(true)
    context.panels.stateHolder.onPlaybackReady()
    val currentLink = context.catalog.store.currentLink() ?: return
    rememberLastSource(context, currentLink)
    val stateUpdated = context.catalog.store.updateSourceState(
        url = currentLink.url,
        state = TvPlayerSourceState(status = TvPlayerSourceStatus.Success),
    )
    if (stateUpdated) {
        postReadyStateForCurrentLink(context)
    }
}

/** Online provider playback only: downloads, home server and trailers have no mirror to pick. */
private fun rememberLastSource(
    context: PlayerScreenCoordinatorContext,
    link: com.lagradost.cloudstream3.utils.ExtractorLink,
) {
    if (context.core.currentLoadResponse == null) return
    val parentId = context.core.currentEpisode?.parentId ?: return
    PlayerLastSourceStore.set(parentId, link.toPreferredLink())
}

internal fun onEmbeddedSubtitlesChanged(
    context: PlayerScreenCoordinatorContext,
    snapshots: List<PlayerEmbeddedSubtitleSnapshot>,
) {
    if (!context.catalog.hasFinalized) return

    val currentLink = context.catalog.store.currentLink() ?: return
    val runtimeSelectedSubtitleId = snapshots.firstOrNull { snapshot ->
        snapshot.isSelected
    }?.subtitle?.getId()
    val storeChanged = context.catalog.store.replaceEmbeddedSubtitles(
        snapshots.map(PlayerEmbeddedSubtitleSnapshot::subtitle),
    )
    val runtimeSelectionChanged = context.panels.stateHolder.onEmbeddedSubtitlesChanged(
        runtimeSelectedSubtitleId = runtimeSelectedSubtitleId,
    )
    if (!storeChanged && !runtimeSelectionChanged) {
        return
    }

    context.catalog.store.refreshOrderedSubtitles()
    subtitleSyncDebugLog(
        "embeddedSubtitlesChanged: linkHash=${currentLink.url.hashCode()}" +
            " count=${snapshots.size}" +
            " runtimeSelectedId=${runtimeSelectedSubtitleId ?: "null"}" +
            " storeChanged=$storeChanged" +
            " runtimeSelectionChanged=$runtimeSelectionChanged" +
            " tracks=${snapshots.joinToString(separator = " | ") { snapshot -> snapshot.toDebugLogString() }}",
    )
    postReadyStateForCurrentLink(context)
}

internal fun onPlaybackError(
    context: PlayerScreenCoordinatorContext,
    error: TvPlayerPlaybackErrorDetails?,
) {
    if (!context.catalog.hasFinalized) return

    val currentLink = context.catalog.store.currentLink()
    if (currentLink != null) {
        context.catalog.store.updateSourceState(
            url = currentLink.url,
            state = TvPlayerSourceState(
                status = TvPlayerSourceStatus.Error,
                httpCode = error?.httpCode,
            ),
        )
    }

    val nextIndex = context.catalog.store.nextIndexAfterFailure(currentLink?.url)
    val nextLink = context.catalog.store.linkAt(nextIndex)
    if (nextLink != null) {
        notifySourceAutoFallback(
            context = context,
            failedLink = currentLink,
        )
        context.catalog.store.updateSourceState(
            url = nextLink.url,
            state = TvPlayerSourceState(status = TvPlayerSourceStatus.Loading),
        )
        context.panels.stateHolder.onSourceChanged(
            newLink = nextLink,
            preserveSourcesPanel = true,
        )
        context.panels.subtitleEncodingController.resetNavigation()
        context.panels.onlineSubtitlesController.resetNavigation()
        context.catalog.store.setCurrentLinkIndex(nextIndex)
        postReadyState(
            context = context,
            link = nextLink,
            currentIndex = nextIndex,
        )
        return
    }

    val uiError = playbackErrorUiModel(error)
    context.core.uiState.value = TvPlayerUiState.Error(
        metadata = context.core.metadata,
        error = uiError,
    )
    reportPlayerHandledError(
        metadata = context.core.metadata,
        uiMessage = uiError.message,
        eventMessage = playbackErrorEventMessage(error),
    )
}

private fun notifySourceAutoFallback(
    context: PlayerScreenCoordinatorContext,
    failedLink: com.lagradost.cloudstream3.utils.ExtractorLink?,
) {
    if (context.panels.uiState.value.activePanel == TvPlayerSidePanel.Sources) {
        return
    }

    val sourceLabel = failedLink?.name
        ?.takeIf { name -> name.isNotBlank() }
        ?: failedLink?.source
            ?.takeIf { source -> source.isNotBlank() }

    val template = stringFromAppContext(
        context = context,
        resId = R.string.tv_player_source_trying_next,
        fallback = "Source \"%1\$s\" failed. Trying the next source…",
    )
    val message = sourceLabel?.let { label ->
        runCatching {
            template.format(label)
        }.getOrElse {
            "Source \"$label\" failed. Trying the next source…"
        }
    } ?: stringFromAppContext(
        context = context,
        resId = R.string.tv_player_source_trying_next_generic,
        fallback = "This source failed. Trying the next one…",
    )

    val qualityLabel = failedLink?.quality?.let { quality ->
        com.lagradost.cloudstream3.utils.Qualities.getStringByInt(quality)
    }?.takeIf { it.isNotBlank() }
    val title = stringFromAppContext(
        context = context,
        resId = R.string.tv_player_notice_source_failed_title,
        fallback = "Source failed",
    )
    val description = stringFromAppContext(
        context = context,
        resId = R.string.tv_player_notice_source_failed_text,
        fallback = "%1\$s %2\$s. Trying the next source…",
    ).let { template ->
        runCatching {
            template.format(sourceLabel ?: "", qualityLabel ?: "").trim()
        }.getOrElse { message }
    }
    context.emitPanelEffect(
        TvPlayerPanelEffect.ShowMessage(
            kind = com.lagradost.cloudstream3.tv.presentation.screens.player.overlay.PlayerNoticeKind.SourceFailed,
            title = title,
            message = description,
        ),
    )
}
