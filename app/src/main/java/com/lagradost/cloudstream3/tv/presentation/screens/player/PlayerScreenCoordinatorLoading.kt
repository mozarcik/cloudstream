package com.lagradost.cloudstream3.tv.presentation.screens.player

import com.lagradost.cloudstream3.tv.presentation.screens.player.state.TvPlaybackGenerator
import android.net.Uri
import android.util.Log
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.isEpisodeBased
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.tv.compat.TrailerPlaybackStore
import com.lagradost.cloudstream3.tv.compat.resume.findReplacementForMissingProvider
import com.lagradost.cloudstream3.tv.presentation.screens.player.core.resolvePlayerPlaybackTarget
import com.lagradost.cloudstream3.tv.presentation.screens.player.panels.TvPlayerPanelsUiState
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.player.DownloadFileGenerator
import com.lagradost.cloudstream3.ui.player.ExtractorLinkGenerator
import com.lagradost.cloudstream3.ui.player.ExtractorUri
import com.lagradost.cloudstream3.ui.player.LOADTYPE_INAPP
import com.lagradost.cloudstream3.ui.player.RepoLinkGenerator
import com.lagradost.cloudstream3.ui.player.VideoGenerator
import com.lagradost.cloudstream3.homeserver.HomeServerApi
import com.lagradost.cloudstream3.homeserver.HomeServerConfig
import com.lagradost.cloudstream3.tv.compat.server.ServerPlaybackGenerator
import com.lagradost.cloudstream3.tv.presentation.screens.player.catalog.PlayerLastSourceStore
import com.lagradost.cloudstream3.ui.player.toSubtitleFetchEpisodeMetadataLog
import com.lagradost.cloudstream3.ui.player.toSubtitleFetchLogPayload
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.getId
import com.lagradost.cloudstream3.ui.result.buildResultEpisode
import com.lagradost.cloudstream3.utils.DOWNLOAD_EPISODE_CACHE
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.getKeys
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import kotlinx.coroutines.CancellationException
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.tv.compat.resume.ResumePlaybackResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DebugTag = "TvPlayerVM"
private const val InitialFinalizeQuietWindowMs = 1_500L

/** Extra time (counted from the first link) to wait for the mirror that played the previous episode. */
private const val PreferredLinkMaxWaitMs = 8_000L
private const val PreferredLinkPollMs = 250L
private const val ReadyRefreshBatchSize = 20
private const val ReadyRefreshDebounceMs = 900L

private data class DownloadedPlaybackTarget(
    val metadata: TvPlayerMetadata,
    val episodes: List<ResultEpisode>,
    val selectedEpisodeIndex: Int,
    val extractorItems: List<ExtractorUri>,
)

private fun playerDiagnosticsLog(message: String) {
    Log.i(DebugTag, message)
}

internal fun retry(context: PlayerScreenCoordinatorContext) {
    context.catalog.loadingJob?.cancel()
    context.catalog.pendingInitialFinalizeJob?.cancel()
    context.catalog.pendingInitialFinalizeJob = null
    context.catalog.prefetchJob?.cancel()
    context.catalog.prefetchJob = null
    context.catalog.prefetchedFromEpisodeId = null
    context.catalog.prefetchingFromEpisodeId = null
    context.catalog.generator = null
    context.catalog.store.reset()
    context.catalog.hasFinalized = false
    context.core.baseMetadata = TvPlayerMetadata.Empty
    context.core.metadata = TvPlayerMetadata.Empty
    context.core.loadingUseBlackBackground = false
    context.core.currentLoadResponse = null
    context.catalog.pendingReadyRefreshChanges = 0
    context.catalog.pendingReadyRefreshJob?.cancel()
    context.catalog.pendingReadyRefreshJob = null
    context.core.currentEpisode = null
    context.core.episodeQueue = emptyList()
    context.core.currentEpisodeIndex = -1
    context.panels.subtitleEncodingController.resetNavigation()
    context.panels.onlineSubtitlesController.reset()
    context.core.playbackProgressState.reset()
    context.panels.stateHolder.reset()
    context.catalog.uiState.value = PlayerCatalogUiState()
    context.panels.uiState.value = TvPlayerPanelsUiState()
    loadSources(context)
}

internal fun skipLoading(context: PlayerScreenCoordinatorContext) {
    if (!context.catalog.store.hasLoadedSources()) {
        return
    }
    finalizeLoading(
        context = context,
        forceError = true,
    )
}

internal fun loadSources(context: PlayerScreenCoordinatorContext) {
    val url = context.savedStateHandle.get<String>(PlayerScreenNavigation.UrlBundleKey).orEmpty()
    val apiName = context.savedStateHandle.get<String>(PlayerScreenNavigation.ApiNameBundleKey).orEmpty()
    val rawPlaybackTarget = context.savedStateHandle
        .get<String>(PlayerScreenNavigation.PlaybackTargetBundleKey)
    val playbackTarget = PlayerScreenNavigation.fromNavigationArg(rawPlaybackTarget)
    val downloadedEpisodeId = (playbackTarget as? PlayerStartTarget.DownloadedEpisode)?.episodeId

    if (playbackTarget !is PlayerStartTarget.ServerItem &&
        downloadedEpisodeId == null && (url.isBlank() || apiName.isBlank())
    ) {
        Log.e(DebugTag, "missing args: url=$url apiName=$apiName")
        val uiError = playerUiErrorFromRes(R.string.error_loading_links_toast)
        context.core.uiState.value = TvPlayerUiState.Error(
            metadata = TvPlayerMetadata.Empty,
            error = uiError,
        )
        reportPlayerHandledError(
            metadata = TvPlayerMetadata.Empty,
            uiMessage = uiError.message,
            eventMessage = "TV player missing navigation args",
        )
        return
    }

    context.catalog.loadingJob = context.coroutineScope.launch {
        if (playbackTarget is PlayerStartTarget.Trailer) {
            applyTrailerPlaybackTarget(context, url, apiName, playbackTarget.index)
            return@launch
        }
        if (playbackTarget is PlayerStartTarget.ServerItem) {
            val serverTarget = withContext(Dispatchers.IO) {
                resolveServerPlaybackTarget(playbackTarget.itemId)
            }
            if (serverTarget == null) {
                val metadata = TvPlayerMetadata(title = apiName, subtitle = "", backdropUri = null, apiName = apiName)
                val uiError = playerUiErrorFromRes(R.string.no_links_found_toast)
                context.core.uiState.value = TvPlayerUiState.Error(metadata = metadata, error = uiError)
                reportPlayerHandledError(
                    metadata = metadata,
                    uiMessage = uiError.message,
                    eventMessage = "TV player server item unavailable id=${playbackTarget.itemId}",
                )
                return@launch
            }
            applyDownloadedPlaybackTarget(
                context = context,
                target = serverTarget.target,
                generator = serverTarget.generator,
            )
            return@launch
        }
        if (downloadedEpisodeId != null) {
            val downloadedTarget = withContext(Dispatchers.IO) {
                resolveDownloadedPlaybackTarget(
                    episodeId = downloadedEpisodeId,
                    fallbackApiName = apiName,
                )
            }
            if (downloadedTarget == null) {
                Log.e(DebugTag, "downloaded playback target unavailable episodeId=$downloadedEpisodeId")
                val metadata = TvPlayerMetadata(
                    title = apiName.ifBlank { "Downloads" },
                    subtitle = "",
                    backdropUri = null,
                    apiName = apiName,
                )
                val uiError = playerUiErrorFromRes(R.string.no_links_found_toast)
                context.core.uiState.value = TvPlayerUiState.Error(
                    metadata = metadata,
                    error = uiError,
                )
                reportPlayerHandledError(
                    metadata = metadata,
                    uiMessage = uiError.message,
                    eventMessage = "TV player downloaded target unavailable episodeId=$downloadedEpisodeId",
                )
                return@launch
            }

            applyDownloadedPlaybackTarget(
                context = context,
                target = downloadedTarget,
            )
            return@launch
        }

        var resolvedApi = APIHolder.getApiFromNameNull(apiName)
        var resolvedUrl = url
        var resolvedPlaybackTarget = playbackTarget
        if (resolvedApi == null) {
            val replacement = withContext(Dispatchers.IO) {
                findReplacementForMissingProvider(apiName = apiName, url = url)
            }
            if (replacement != null) {
                Log.i(
                    DebugTag,
                    "provider $apiName missing, replaced by ${replacement.api.name} url=${replacement.url}",
                )
                resolvedApi = replacement.api
                resolvedUrl = replacement.url
                resolvedPlaybackTarget = (playbackTarget as? PlayerStartTarget.ResumeEpisode)
                    ?.let { resume ->
                        PlayerStartTarget.RemappedResume(
                            episodeId = resume.episodeId,
                            previousParentId = replacement.previousParentId,
                        )
                    } ?: playbackTarget
            }
        }
        val api = resolvedApi
        if (api == null) {
            Log.e(DebugTag, "provider not found api=$apiName")
            val metadata = TvPlayerMetadata(
                title = apiName,
                subtitle = "",
                backdropUri = null,
                apiName = apiName,
            )
            val uiError = playerUiErrorFromRes(R.string.error_loading_links_toast)
            context.core.uiState.value = TvPlayerUiState.Error(
                metadata = metadata,
                error = uiError,
            )
            reportPlayerHandledError(
                metadata = metadata,
                uiMessage = uiError.message,
                eventMessage = "TV player provider not found api=$apiName",
            )
            return@launch
        }
        val url = resolvedUrl
        val apiName = api.name
        val playbackTarget = resolvedPlaybackTarget

        val repository = APIRepository(api)
        val target = withContext(Dispatchers.IO) {
            resolvePlayerPlaybackTarget(
                repository = repository,
                url = url,
                apiName = apiName,
                startTarget = playbackTarget,
            )
        }

        if (target == null) {
            // No playable target: the page still tells the title and, for a series, the episode that
            // would have played (mockup PlayerErrors: "<title> • S<n>:E<n> • <source>").
            val page = withContext(Dispatchers.IO) {
                (repository.load(url) as? Resource.Success)?.value
            }
            val pageEpisode = (page as? TvSeriesLoadResponse)?.let { series ->
                (playbackTarget as? PlayerStartTarget.ResumeEpisode)?.let { resume ->
                    ResumePlaybackResolver.findSeriesEpisodeById(
                        episodes = series.episodes,
                        parentId = series.getId(),
                        episodeId = resume.episodeId,
                    )
                } ?: series.episodes.minWithOrNull(
                    compareBy<Episode>({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }),
                )
            }
            val season = pageEpisode?.season?.takeIf { value -> value > 0 }
            val episodeNumber = pageEpisode?.episode?.takeIf { value -> value > 0 }
            val metadata = TvPlayerMetadata(
                title = page?.name?.takeIf { name -> name.isNotBlank() }
                    ?: context.core.metadata.title.takeIf { title -> title.isNotBlank() }
                    ?: apiName,
                subtitle = "",
                backdropUri = null,
                apiName = apiName,
                season = season,
                episode = episodeNumber,
                isEpisodeBased = pageEpisode != null && season != null && episodeNumber != null,
            )
            val uiError = playerUiErrorFromRes(R.string.no_links_found_toast)
            context.core.uiState.value = TvPlayerUiState.Error(
                metadata = metadata,
                error = uiError,
            )
            reportPlayerHandledError(
                metadata = metadata,
                uiMessage = uiError.message,
                eventMessage = "TV player resolved no playable links api=$apiName",
            )
            return@launch
        }

        context.core.baseMetadata = target.metadata.copy(
            season = null,
            episode = null,
            episodeTitle = null,
        )
        context.core.metadata = target.metadata
        context.core.currentEpisode = target.episode
        context.core.episodeQueue = target.episodes
        context.core.currentEpisodeIndex = target.selectedEpisodeIndex
        context.core.currentLoadResponse = target.page
        if (context.catalog.store.preferredLink == null) {
            context.catalog.store.preferredLink = PlayerLastSourceStore.get(target.episode.parentId)
        }
        context.panels.subtitleEncodingController.resetNavigation()
        context.panels.onlineSubtitlesController.reset(
            query = defaultOnlineSubtitlesQuery(context),
        )
        context.core.playbackProgressState.onEpisodeChanged(
            episode = target.episode,
            nextEpisode = target.episodes.getOrNull(target.selectedEpisodeIndex + 1),
        )
        context.catalog.generator = TvPlaybackGenerator(
            RepoLinkGenerator(
                episodes = target.episodes,
                page = target.page,
            ),
            target.selectedEpisodeIndex,
        )
        context.core.loadingUseBlackBackground = false
        loadCurrentGeneratorEpisodeSources(
            context = context,
            showLoadingState = true,
            clearPublicUiState = true,
        )
    }
}

private suspend fun resolveDownloadedPlaybackTarget(
    episodeId: Int,
    fallbackApiName: String,
): DownloadedPlaybackTarget? {
    val appContext = CloudStreamApp.context ?: return null
    val cachedEpisodes = appContext.getKeys(DOWNLOAD_EPISODE_CACHE)
        .mapNotNull { key ->
            appContext.getKey<DownloadObjects.DownloadEpisodeCached>(key)
        }
    val selectedEpisode = cachedEpisodes.firstOrNull { episode ->
        episode.id == episodeId
    } ?: return null
    val header = appContext.getKey<DownloadObjects.DownloadHeaderCached>(
        DOWNLOAD_HEADER_CACHE,
        selectedEpisode.parentId.toString()
    )

    val sourceName = header?.apiName?.ifBlank { null }
        ?: fallbackApiName.ifBlank { "Downloaded" }
    val title = header?.name?.ifBlank { null }
        ?: selectedEpisode.name?.ifBlank { null }
        ?: appContext.getString(R.string.downloaded_file)
    val episodeTitle = selectedEpisode.name
        ?.takeIf { name -> name.isNotBlank() && !name.equals(title, ignoreCase = true) }
    val season = selectedEpisode.season?.takeIf { value -> value > 0 }
    val episodeNumber = selectedEpisode.episode.takeIf { value -> value > 0 }
    val isEpisodeBased = header?.type?.isEpisodeBased() == true ||
        (season != null && episodeNumber != null)
    val tvType = header?.type ?: if (isEpisodeBased) TvType.TvSeries else TvType.Movie

    val downloadedLabel = appContext.getString(R.string.downloaded)

    val metadata = TvPlayerMetadata(
        title = title,
        subtitle = downloadedLabel,
        backdropUri = header?.backdrop ?: header?.poster ?: selectedEpisode.poster,
        apiName = sourceName,
        season = season,
        episode = episodeNumber,
        episodeTitle = episodeTitle,
        isEpisodeBased = isEpisodeBased,
    )

    val orderedEpisodes = (cachedEpisodes + selectedEpisode)
        .asSequence()
        .filter { episode -> episode.parentId == selectedEpisode.parentId }
        .distinctBy { episode -> episode.id }
        .sortedWith(
            compareBy<DownloadObjects.DownloadEpisodeCached> { episode -> episode.season ?: 0 }
                .thenBy { episode -> episode.episode }
        )
        .toList()

    val extractorItems = mutableListOf<ExtractorUri>()
    val resultEpisodes = orderedEpisodes.mapIndexedNotNull { index, episode ->
        val downloadInfo = appContext.getKey<DownloadObjects.DownloadedFileInfo>(
            VideoDownloadManager.KEY_DOWNLOAD_INFO,
            episode.id.toString()
        ) ?: return@mapIndexedNotNull null

        extractorItems += ExtractorUri(
            uri = Uri.EMPTY,
            id = episode.id,
            parentId = episode.parentId,
            name = episode.name ?: title,
            season = episode.season,
            episode = episode.episode,
            headerName = title,
            tvType = tvType,
            basePath = downloadInfo.basePath,
            displayName = downloadInfo.displayName,
            relativePath = downloadInfo.relativePath,
        )

        val resolvedSeason = episode.season?.takeIf { value -> value > 0 }
        buildResultEpisode(
            headerName = title,
            name = episode.name ?: title,
            poster = episode.poster ?: header?.poster,
            episode = episode.episode,
            seasonIndex = resolvedSeason,
            season = resolvedSeason,
            data = "download://${episode.id}",
            apiName = sourceName,
            id = episode.id,
            index = index,
            description = episode.description,
            rating = episode.score,
            tvType = tvType,
            parentId = episode.parentId,
        )
    }

    if (extractorItems.isEmpty() || resultEpisodes.isEmpty()) {
        val fallbackFile = VideoDownloadManager.getDownloadFileInfo(
            appContext,
            selectedEpisode.id
        ) ?: return null
        extractorItems += ExtractorUri(
            uri = fallbackFile.path,
            id = selectedEpisode.id,
            parentId = selectedEpisode.parentId,
            name = selectedEpisode.name ?: title,
            season = selectedEpisode.season,
            episode = selectedEpisode.episode,
            headerName = title,
            tvType = tvType,
        )
    }

    val selectedEpisodeIndex = resultEpisodes.indexOfFirst { episode ->
        episode.id == selectedEpisode.id
    }.takeIf { index -> index >= 0 } ?: 0

    return DownloadedPlaybackTarget(
        metadata = metadata,
        episodes = if (resultEpisodes.isEmpty()) {
            listOf(
                buildResultEpisode(
                    headerName = title,
                    name = episodeTitle ?: title,
                    poster = selectedEpisode.poster ?: header?.poster,
                    episode = episodeNumber ?: 0,
                    seasonIndex = season,
                    season = season,
                    data = "download://${selectedEpisode.id}",
                    apiName = sourceName,
                    id = selectedEpisode.id,
                    index = 0,
                    description = selectedEpisode.description,
                    rating = selectedEpisode.score,
                    tvType = tvType,
                    parentId = selectedEpisode.parentId,
                )
            )
        } else {
            resultEpisodes
        },
        selectedEpisodeIndex = selectedEpisodeIndex,
        extractorItems = extractorItems,
    )
}

private class ServerPlaybackTarget(
    val target: DownloadedPlaybackTarget,
    val generator: VideoGenerator<*>,
)

/** Episodes of the same show stored on the home server, ordered like the downloaded ones (season, episode). */
private suspend fun resolveServerPlaybackTarget(itemId: String): ServerPlaybackTarget? {
    val appContext = CloudStreamApp.context ?: return null
    val api = HomeServerApi(HomeServerConfig.baseUrl(appContext) ?: return null)
    val all = runCatching { api.library() }.getOrNull() ?: return null
    val selected = all.firstOrNull { it.id == itemId } ?: return null
    val items = all
        .filter { it.parentId != null && it.parentId == selected.parentId }
        .ifEmpty { listOf(selected) }
        .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
    val isEpisodeBased = selected.season != null && selected.episode != null
    val tvType = if (isEpisodeBased) TvType.TvSeries else TvType.Movie
    val sourceName = selected.apiName.ifBlank { appContext.getString(R.string.home_server) }
    val showTitle = selected.title

    val extractorItems = items.map { item ->
        ExtractorUri(
            uri = Uri.EMPTY,
            id = item.episodeId ?: item.id.hashCode(),
            parentId = item.parentId,
            name = item.title,
            season = item.season,
            episode = item.episode,
            headerName = showTitle,
            tvType = tvType,
        )
    }
    val episodes = items.mapIndexed { index, item ->
        val season = item.season?.takeIf { it > 0 }
        buildResultEpisode(
            headerName = showTitle,
            name = item.title,
            poster = item.poster,
            episode = item.episode ?: 0,
            seasonIndex = season,
            season = season,
            data = "server://${item.id}",
            apiName = sourceName,
            id = item.episodeId ?: item.id.hashCode(),
            index = index,
            description = null,
            rating = null,
            tvType = tvType,
            parentId = item.parentId ?: 0,
        )
    }
    val metadata = TvPlayerMetadata(
        title = showTitle,
        subtitle = appContext.getString(R.string.home_server),
        backdropUri = selected.poster,
        apiName = sourceName,
        season = selected.season?.takeIf { it > 0 },
        episode = selected.episode?.takeIf { it > 0 },
        episodeTitle = null,
        isEpisodeBased = isEpisodeBased,
    )
    val selectedIndex = items.indexOfFirst { it.id == itemId }.coerceAtLeast(0)
    return ServerPlaybackTarget(
        target = DownloadedPlaybackTarget(metadata, episodes, selectedIndex, extractorItems),
        generator = ServerPlaybackGenerator(items, extractorItems, api),
    )
}

private suspend fun applyDownloadedPlaybackTarget(
    context: PlayerScreenCoordinatorContext,
    target: DownloadedPlaybackTarget,
    generator: VideoGenerator<*>? = null,
) {
    val selectedEpisode = target.episodes.getOrNull(target.selectedEpisodeIndex) ?: return
    context.core.baseMetadata = target.metadata.copy(
        season = null,
        episode = null,
        episodeTitle = null,
    )
    context.core.loadingUseBlackBackground = false
    context.core.metadata = resolveEpisodeMetadata(
        baseMetadata = context.core.baseMetadata,
        episode = selectedEpisode,
    )
    context.core.currentEpisode = selectedEpisode
    context.core.episodeQueue = target.episodes
    context.core.currentEpisodeIndex = target.selectedEpisodeIndex
    context.core.currentLoadResponse = null
    context.panels.subtitleEncodingController.resetNavigation()
    context.panels.onlineSubtitlesController.reset(
        query = defaultOnlineSubtitlesQuery(context),
    )
    context.core.playbackProgressState.onEpisodeChanged(
        episode = selectedEpisode,
        nextEpisode = target.episodes.getOrNull(target.selectedEpisodeIndex + 1),
    )
    context.catalog.generator = TvPlaybackGenerator(
        generator ?: DownloadFileGenerator(episodes = target.extractorItems),
        target.selectedEpisodeIndex,
    )
    playerDiagnosticsLog(
        "offline playback prepared episodeId=${selectedEpisode.id} items=${target.extractorItems.size}" +
            " selectedIndex=${target.selectedEpisodeIndex}"
    )
    loadCurrentGeneratorEpisodeSources(
        context = context,
        showLoadingState = true,
        clearPublicUiState = true,
    )
}

/** Trailer of the details page: its already resolved links play as a single item without queue or progress. */
private suspend fun applyTrailerPlaybackTarget(
    context: PlayerScreenCoordinatorContext,
    url: String,
    apiName: String,
    index: Int,
) {
    val entry = TrailerPlaybackStore.get(url)
    val links = entry?.trailers?.getOrNull(index)?.links
    val metadata = TvPlayerMetadata(
        title = entry?.title ?: apiName,
        subtitle = stringFromAppContext(context = context, resId = R.string.trailer, fallback = "Trailer"),
        backdropUri = null,
        apiName = apiName,
    )
    if (links.isNullOrEmpty()) {
        val uiError = playerUiErrorFromRes(R.string.no_links_found_toast)
        context.core.uiState.value = TvPlayerUiState.Error(metadata = metadata, error = uiError)
        reportPlayerHandledError(
            metadata = metadata,
            uiMessage = uiError.message,
            eventMessage = "TV player trailer unavailable index=$index",
        )
        return
    }
    context.core.baseMetadata = metadata
    context.core.metadata = metadata
    context.core.loadingUseBlackBackground = false
    context.core.currentEpisode = null
    context.core.episodeQueue = emptyList()
    context.core.currentEpisodeIndex = 0
    context.core.currentLoadResponse = null
    context.panels.subtitleEncodingController.resetNavigation()
    context.panels.onlineSubtitlesController.reset(
        query = defaultOnlineSubtitlesQuery(context),
    )
    context.core.playbackProgressState.onEpisodeChanged(episode = null, nextEpisode = null)
    context.catalog.generator = TvPlaybackGenerator(ExtractorLinkGenerator(links, emptyList()), 0)
    loadCurrentGeneratorEpisodeSources(
        context = context,
        showLoadingState = true,
        clearPublicUiState = true,
    )
}

private fun resetGeneratorLoadState(
    context: PlayerScreenCoordinatorContext,
    clearPublicUiState: Boolean,
) {
    context.catalog.store.reset()
    context.catalog.hasFinalized = false
    context.catalog.pendingInitialFinalizeJob?.cancel()
    context.catalog.pendingInitialFinalizeJob = null
    context.catalog.pendingReadyRefreshChanges = 0
    context.catalog.pendingReadyRefreshJob?.cancel()
    context.catalog.pendingReadyRefreshJob = null
    context.panels.stateHolder.onSourceChanged(newLink = null)
    context.panels.uiState.value = TvPlayerPanelsUiState()
    if (clearPublicUiState) {
        context.catalog.uiState.value = PlayerCatalogUiState()
    }
}

internal suspend fun loadCurrentGeneratorEpisodeSources(
    context: PlayerScreenCoordinatorContext,
    showLoadingState: Boolean,
    clearPublicUiState: Boolean,
    beforeFinalize: (() -> Unit)? = null,
) {
    val generator = context.catalog.generator ?: return
    var beforeFinalizeApplied = false

    fun applyBeforeFinalizeIfNeeded() {
        if (beforeFinalizeApplied) return
        beforeFinalize?.invoke()
        beforeFinalizeApplied = true
    }

    resetGeneratorLoadState(
        context = context,
        clearPublicUiState = clearPublicUiState,
    )

    if (showLoadingState) {
        postLoadingState(context)
    }

    try {
        withContext(Dispatchers.IO) {
            val loadingScope = this
            val subtitleEpisodeMetadata = context.core.currentEpisode.toSubtitleFetchEpisodeMetadataLog()
            generator.generateLinks(
                clearCache = false,
                sourceTypes = LOADTYPE_INAPP,
                callback = { (link, uri) ->
                    val playableLink = playableLinkFromGenerator(
                        extractorLink = link,
                        extractorUri = uri,
                    ) ?: return@generateLinks
                    if (playableLink.url.isBlank()) return@generateLinks
                    val inserted = context.catalog.store.insertLink(playableLink)
                    if (!inserted) return@generateLinks
                    loadingScope.launch(Dispatchers.Main.immediate) {
                        if (context.catalog.hasFinalized) {
                            onBackgroundDataInsertedAfterFinalize(context)
                        } else {
                            applyBeforeFinalizeIfNeeded()
                            schedulePendingInitialFinalize(context)
                            if (showLoadingState) {
                                postLoadingState(context)
                            }
                        }
                    }
                },
                subtitleCallback = { subtitle ->
                    val inserted = context.catalog.store.insertSubtitle(subtitle)
                    playerDiagnosticsLog(
                        "subtitle fetched [tv-generator]: inserted=$inserted " +
                            subtitle.toSubtitleFetchLogPayload() +
                            " $subtitleEpisodeMetadata",
                    )
                    if (!inserted) return@generateLinks
                    loadingScope.launch(Dispatchers.Main.immediate) {
                        if (context.catalog.hasFinalized) {
                            onBackgroundDataInsertedAfterFinalize(context)
                        }
                    }
                },
            )
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        logError(throwable)
    }

    applyBeforeFinalizeIfNeeded()
    flushPendingReadyRefresh(
        context = context,
        force = true,
    )
    finalizeLoading(
        context = context,
        forceError = true,
    )
}

@Suppress("DEPRECATION_ERROR")
private fun playableLinkFromGenerator(
    extractorLink: ExtractorLink?,
    extractorUri: ExtractorUri?,
): ExtractorLink? {
    if (extractorLink != null) {
        return extractorLink
    }

    val resolvedUri = extractorUri?.uri?.takeIf { uri -> uri != Uri.EMPTY } ?: return null
    val resolvedSource = extractorUri.headerName
        ?.takeIf { source -> source.isNotBlank() }
        ?: extractorUri.name.takeIf { name -> name.isNotBlank() }
        ?: "Downloaded"
    val resolvedName = extractorUri.name.takeIf { name -> name.isNotBlank() } ?: resolvedSource

    return ExtractorLink(
        source = resolvedSource,
        name = resolvedName,
        url = resolvedUri.toString(),
        referer = "",
        quality = 0,
        type = INFER_TYPE,
    )
}

internal fun postLoadingState(context: PlayerScreenCoordinatorContext) {
    if (context.catalog.hasFinalized) return
    context.core.uiState.value = TvPlayerUiState.LoadingSources(
        metadata = resolveLoadingStateMetadata(context),
        loadedSources = context.catalog.store.loadedSourcesCount(),
        canSkip = context.catalog.store.hasLoadedSources(),
        useBlackBackground = context.core.loadingUseBlackBackground,
    )
}

private fun resolveLoadingStateMetadata(context: PlayerScreenCoordinatorContext): TvPlayerMetadata {
    val fallbackTitle = stringFromAppContext(
        context = context,
        resId = R.string.loading,
        fallback = "Loading...",
    )
    val currentMetadata = context.core.metadata
    val resolvedTitle = currentMetadata.title.takeIf { title ->
        title.isNotBlank()
    } ?: context.core.currentEpisode?.name?.takeIf { episodeName ->
        episodeName.isNotBlank()
    } ?: context.core.currentEpisode?.headerName?.takeIf { headerName ->
        headerName.isNotBlank()
    } ?: fallbackTitle

    return currentMetadata.copy(title = resolvedTitle)
}

internal fun schedulePendingInitialFinalize(context: PlayerScreenCoordinatorContext) {
    if (context.catalog.hasFinalized || !context.catalog.store.hasLoadedSources()) {
        return
    }

    context.catalog.pendingInitialFinalizeJob?.cancel()
    context.catalog.pendingInitialFinalizeJob = context.coroutineScope.launch {
        delay(InitialFinalizeQuietWindowMs)
        while (context.catalog.store.isWaitingForPreferredLink(PreferredLinkMaxWaitMs)) {
            delay(PreferredLinkPollMs)
        }
        context.catalog.pendingInitialFinalizeJob = null
        if (context.catalog.hasFinalized || !context.catalog.store.hasLoadedSources()) {
            return@launch
        }

        playerDiagnosticsLog(
            "initial finalize quiet window elapsed:" +
                " loadedSources=${context.catalog.store.loadedSourcesCount()}",
        )
        finalizeLoading(
            context = context,
            forceError = false,
        )
    }
}

internal fun onBackgroundDataInsertedAfterFinalize(context: PlayerScreenCoordinatorContext) {
    if (!context.catalog.hasFinalized) return

    context.catalog.pendingReadyRefreshChanges += 1
    playerDiagnosticsLog(
        "background player data inserted after finalize:" +
            " pendingChanges=${context.catalog.pendingReadyRefreshChanges}" +
            " selectionPanelOpen=${isSelectionPanelOpen(context)}",
    )

    if (isSelectionPanelOpen(context)) {
        return
    }

    if (context.catalog.pendingReadyRefreshChanges >= ReadyRefreshBatchSize) {
        flushPendingReadyRefresh(
            context = context,
            force = false,
        )
        return
    }

    schedulePendingReadyRefresh(context)
}

internal fun flushPendingReadyRefresh(
    context: PlayerScreenCoordinatorContext,
    force: Boolean,
) {
    if (!context.catalog.hasFinalized) return
    if (!force && context.catalog.pendingReadyRefreshChanges <= 0) return

    playerDiagnosticsLog(
        "flushPendingReadyRefresh: force=$force pendingChanges=${context.catalog.pendingReadyRefreshChanges}",
    )
    context.catalog.pendingReadyRefreshJob?.cancel()
    context.catalog.pendingReadyRefreshJob = null
    context.catalog.pendingReadyRefreshChanges = 0
    refreshReadyStateFromLoadedData(context)
}

internal fun schedulePendingReadyRefresh(context: PlayerScreenCoordinatorContext) {
    if (context.catalog.pendingReadyRefreshJob?.isActive == true) {
        return
    }

    context.catalog.pendingReadyRefreshJob = context.coroutineScope.launch {
        delay(ReadyRefreshDebounceMs)
        context.catalog.pendingReadyRefreshJob = null
        if (!context.catalog.hasFinalized || isSelectionPanelOpen(context)) {
            return@launch
        }
        flushPendingReadyRefresh(
            context = context,
            force = false,
        )
    }
}

internal fun refreshReadyStateFromLoadedData(context: PlayerScreenCoordinatorContext) {
    if (!context.catalog.hasFinalized) return
    val rebuilt = context.catalog.store.rebuildOrderedData()
    if (!rebuilt) return
    playerDiagnosticsLog(
        "refreshReadyStateFromLoadedData: subtitles=${context.catalog.store.orderedSubtitles.size}" +
            " links=${context.catalog.store.orderedLinks.size}" +
            " currentIndex=${context.catalog.store.currentLinkIndex}",
    )
    val resolvedCurrentIndex = context.catalog.store.currentLinkIndex
    updateCatalogUiState(
        context = context,
        currentIndex = resolvedCurrentIndex,
        link = context.catalog.store.orderedLinks[resolvedCurrentIndex],
    )
    refreshPanelsUiStateForCurrentLink(context)
}

internal fun finalizeLoading(
    context: PlayerScreenCoordinatorContext,
    forceError: Boolean,
) {
    if (context.catalog.hasFinalized) return
    context.catalog.pendingInitialFinalizeJob?.cancel()
    context.catalog.pendingInitialFinalizeJob = null

    val rebuilt = context.catalog.store.rebuildOrderedData(currentUrl = null)
    if (rebuilt) {
        val firstLink = context.catalog.store.markInitialLinkLoading() ?: return
        context.panels.stateHolder.onSourceChanged(firstLink)
        context.catalog.hasFinalized = true
        context.core.loadingUseBlackBackground = false
        postReadyState(
            context = context,
            link = firstLink,
            currentIndex = context.catalog.store.currentLinkIndex,
        )
        return
    }

    if (forceError) {
        context.catalog.hasFinalized = true
        context.core.loadingUseBlackBackground = false
        val uiError = playerUiErrorFromRes(R.string.no_links_found_toast)
        context.core.uiState.value = TvPlayerUiState.Error(
            metadata = context.core.metadata,
            error = uiError,
        )
        reportPlayerHandledError(
            metadata = context.core.metadata,
            uiMessage = uiError.message,
            eventMessage = "TV player exhausted all links during finalizeLoading",
        )
    }
}
