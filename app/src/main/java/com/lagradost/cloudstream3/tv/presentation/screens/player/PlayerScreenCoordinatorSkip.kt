package com.lagradost.cloudstream3.tv.presentation.screens.player

import android.os.SystemClock
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.tv.presentation.screens.player.skip.IntroSkipSample
import com.lagradost.cloudstream3.tv.presentation.screens.player.skip.PlayerShowStatsStore
import com.lagradost.cloudstream3.tv.presentation.screens.player.skip.ShowPlaybackStats
import com.lagradost.cloudstream3.tv.presentation.screens.player.skip.UnknownParentId
import com.lagradost.cloudstream3.utils.videoskip.SkipAPI
import com.lagradost.cloudstream3.utils.videoskip.SkipType
import com.lagradost.cloudstream3.utils.videoskip.VideoSkipStamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A jump between two progress ticks (500 ms apart) larger than this is a seek, not playback. */
private const val SeekJumpThresholdMs = 5_000L
/** Separate D-pad presses (+10 s each) closer than this form one seek. */
private const val SeekMergeGapMs = 3_000L
/** Regular ticks needed before a jump counts as a user seek (skips the resume seek on start). */
private const val SeekArmTicks = 4
private const val IntroMaxStartMs = 10 * 60_000L
private const val IntroMinLengthMs = 45_000L
private const val IntroMaxLengthMs = 150_000L
private const val CreditsMinLeadMs = 15_000L
private const val CreditsMaxLeadMs = 6 * 60_000L
private const val CreditsMaxLeadFraction = 0.25

private val OpeningSkipTypes = setOf(SkipType.Opening, SkipType.Intro, SkipType.MixedOpening)
private val EndingSkipTypes = setOf(SkipType.Ending, SkipType.Credits, SkipType.MixedEnding)

/** Skip chips and the learned per-show stats: database stamps (SkipAPI) and what the user did before. */
internal class PlayerSkipState {
    var durationMs: Long = 0L
    var stampsEpisodeId: Int? = null
    var stampsJob: Job? = null
    var stamps: List<VideoSkipStamp> = emptyList()
    var statsParentId: Int? = null
    var stats: ShowPlaybackStats = ShowPlaybackStats()

    // Seek tracking, reset whenever the link or the episode changes.
    var trackedKey: Pair<Int?, String?>? = null
    var lastPositionMs: Long = 0L
    var lastSampleAtMs: Long = 0L
    var regularTicks: Int = 0
    var seekStartMs: Long = -1L
    var seekEndMs: Long = 0L
    var lastJumpAtMs: Long = 0L
    /** Set by a "Skip" chip press: the jump it causes is not the user's own seek. */
    var ignoreNextJump: Boolean = false
}

internal fun onSkipProgress(
    context: PlayerScreenCoordinatorContext,
    positionMs: Long,
    durationMs: Long,
) {
    if (!context.catalog.hasFinalized || durationMs <= 0L) return
    val skip = context.skip
    if (skip.durationMs != durationMs) {
        val hadDuration = skip.durationMs > 0L
        skip.durationMs = durationMs
        // The up-next lead of database stamps depends on the duration.
        if (!hadDuration) postReadyStateForCurrentLink(context)
    }
    maybeLoadSkipStamps(context, durationMs)
    trackUserSeek(context, positionMs)
}

/** The user moved to the next episode by hand: remember how long before the end. */
internal fun recordManualNextEpisode(
    context: PlayerScreenCoordinatorContext,
    positionMs: Long,
    durationMs: Long,
) {
    recordCreditsLead(context, positionMs, durationMs, minWatchedFraction = 0.5)
}

/** The user left the player near the end: they did not want the credits either. */
internal fun recordPlayerExit(
    context: PlayerScreenCoordinatorContext,
    positionMs: Long,
    durationMs: Long,
) {
    recordCreditsLead(context, positionMs, durationMs, minWatchedFraction = 0.8)
}

internal fun onSkipSegmentUsed(context: PlayerScreenCoordinatorContext) {
    context.skip.ignoreNextJump = true
}

internal fun buildSkipHints(context: PlayerScreenCoordinatorContext): TvPlayerSkipHints {
    val episode = context.core.currentEpisode ?: return TvPlayerSkipHints()
    val skip = context.skip
    val stamps = skip.stamps.takeIf { skip.stampsEpisodeId == episode.id }.orEmpty()
    val segments = stamps.map { stamp -> stamp.toSegment(context) }.toMutableList()
    val stats = if (isLearnable(context)) showStats(context, episode.parentId) else ShowPlaybackStats()

    if (stamps.none { it.timestamp.type in OpeningSkipTypes }) {
        stats.learnedIntro()?.let { intro ->
            segments += TvPlayerSkipSegment(
                startMs = intro.windowStartMs,
                endMs = intro.windowEndMs,
                label = stringFromAppContext(context, R.string.tv_player_skip_intro, "Skip intro"),
                action = TvPlayerSkipAction.SeekBy(intro.lengthMs),
            )
        }
    }

    val stampLeadMs = stamps
        .firstOrNull { it.skipToNextEpisode && it.timestamp.type in EndingSkipTypes }
        ?.let { stamp -> skip.durationMs.takeIf { it > 0L }?.minus(stamp.timestamp.startMs) }
        ?.takeIf { it > 0L }
    val learnedLeadMs = stats.learnedCreditsLeadMs()
    val hasNext = resolveNextEpisodeIndex(
        currentEpisodeIndex = context.core.currentEpisodeIndex,
        totalEpisodes = context.core.episodeQueue.size,
    ) != null
    // Learned credits start: a "Next episode" chip, not the Up next card. The chip takes no focus,
    // so OK / seeking keep working if the guess is early; the card still opens for the last 8/30 s.
    if (stampLeadMs == null && learnedLeadMs != null && hasNext && skip.durationMs > 0L) {
        segments += TvPlayerSkipSegment(
            startMs = skip.durationMs - learnedLeadMs,
            endMs = skip.durationMs,
            label = stringFromAppContext(context, R.string.next_episode, "Next episode"),
            action = TvPlayerSkipAction.NextEpisode,
        )
    }
    return TvPlayerSkipHints(
        segments = segments.sortedBy { it.startMs },
        creditsLeadMs = stampLeadMs ?: learnedLeadMs,
    )
}

/** Prefetch the next episode ~2 min before the learned credits, not only from 85 %. */
internal fun learnedPrefetchLeadMs(context: PlayerScreenCoordinatorContext): Long? {
    val state = context.core.uiState.value as? TvPlayerUiState.Ready ?: return null
    return state.skipHints.creditsLeadMs?.plus(2 * 60_000L)
}

private fun VideoSkipStamp.toSegment(context: PlayerScreenCoordinatorContext): TvPlayerSkipSegment {
    val label = when {
        skipToNextEpisode -> stringFromAppContext(context, R.string.next_episode, "Next episode")
        timestamp.type in OpeningSkipTypes && timestamp.label == null ->
            stringFromAppContext(context, R.string.tv_player_skip_intro, "Skip intro")
        else -> {
            val name = timestamp.label ?: stringFromAppContext(context, timestamp.type.res, timestamp.type.name)
            val format = stringFromAppContext(context, R.string.skip_type_format, "Skip %s")
            runCatching { format.format(name) }.getOrElse { "Skip $name" }
        }
    }
    return TvPlayerSkipSegment(
        startMs = timestamp.startMs,
        endMs = timestamp.endMs,
        label = label,
        action = if (skipToNextEpisode) TvPlayerSkipAction.NextEpisode else TvPlayerSkipAction.SeekTo(timestamp.endMs),
    )
}

private fun maybeLoadSkipStamps(context: PlayerScreenCoordinatorContext, durationMs: Long) {
    val episode = context.core.currentEpisode ?: return
    val skip = context.skip
    if (skip.stampsEpisodeId == episode.id) return
    skip.stampsJob?.cancel()
    skip.stampsEpisodeId = episode.id
    skip.stamps = emptyList()
    val page = context.core.currentLoadResponse ?: return
    if (!isSkipDatabaseEnabled()) return
    val hasNext = resolveNextEpisodeIndex(
        currentEpisodeIndex = context.core.currentEpisodeIndex,
        totalEpisodes = context.core.episodeQueue.size,
    ) != null
    skip.stampsJob = context.coroutineScope.launch {
        try {
            val stamps = withContext(Dispatchers.IO) {
                SkipAPI.videoStamps(page, episode, durationMs, hasNext)
            }
            if (skip.stampsEpisodeId != episode.id) return@launch
            skip.stamps = stamps
            if (stamps.isNotEmpty()) postReadyStateForCurrentLink(context)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            logError(throwable)
        }
    }
}

private fun trackUserSeek(context: PlayerScreenCoordinatorContext, positionMs: Long) {
    val skip = context.skip
    val now = SystemClock.elapsedRealtime()
    val key = context.core.currentEpisode?.id to context.catalog.store.currentLink()?.url
    if (skip.trackedKey != key) {
        skip.trackedKey = key
        skip.lastPositionMs = positionMs
        skip.lastSampleAtMs = now
        skip.regularTicks = 0
        skip.seekStartMs = -1L
        skip.ignoreNextJump = false
        return
    }
    val previousPositionMs = skip.lastPositionMs
    val deltaMs = positionMs - previousPositionMs
    val elapsedMs = now - skip.lastSampleAtMs
    skip.lastPositionMs = positionMs
    skip.lastSampleAtMs = now

    val isForwardJump = deltaMs > elapsedMs + SeekJumpThresholdMs
    val isBackwardJump = deltaMs < -SeekJumpThresholdMs
    when {
        isForwardJump && skip.ignoreNextJump -> {
            skip.ignoreNextJump = false
            skip.seekStartMs = -1L
            skip.regularTicks = 0
        }
        isForwardJump || (isBackwardJump && skip.seekStartMs >= 0L) -> {
            // A step back right after seeking forward corrects an overshoot: same seek.
            if (skip.seekStartMs < 0L && skip.regularTicks >= SeekArmTicks) skip.seekStartMs = previousPositionMs
            skip.seekEndMs = positionMs
            skip.lastJumpAtMs = now
            skip.regularTicks = 0
        }
        isBackwardJump -> skip.regularTicks = 0
        else -> skip.regularTicks += 1
    }

    if (skip.seekStartMs >= 0L && now - skip.lastJumpAtMs > SeekMergeGapMs) {
        val startMs = skip.seekStartMs
        val lengthMs = skip.seekEndMs - startMs
        skip.seekStartMs = -1L
        if (startMs <= IntroMaxStartMs && lengthMs in IntroMinLengthMs..IntroMaxLengthMs) {
            val episodeId = context.core.currentEpisode?.id
                recordIntroSkip(context, IntroSkipSample(startMs = startMs, lengthMs = lengthMs, episodeId = episodeId))
        }
    }
}

private fun recordIntroSkip(context: PlayerScreenCoordinatorContext, sample: IntroSkipSample) {
    if (!isLearnable(context)) return
    val parentId = context.core.currentEpisode?.parentId ?: return
    updateShowStats(context, parentId) { stats -> stats.withIntroSkip(sample) }
}

private fun recordCreditsLead(
    context: PlayerScreenCoordinatorContext,
    positionMs: Long,
    durationMs: Long,
    minWatchedFraction: Double,
) {
    if (!isLearnable(context) || durationMs <= 0L) return
    val parentId = context.core.currentEpisode?.parentId ?: return
    val leadMs = durationMs - positionMs
    if (positionMs < durationMs * minWatchedFraction) return
    if (leadMs !in CreditsMinLeadMs..CreditsMaxLeadMs || leadMs > durationMs * CreditsMaxLeadFraction) return
    updateShowStats(context, parentId) { stats -> stats.withCreditsLead(leadMs) }
}

private fun showStats(context: PlayerScreenCoordinatorContext, parentId: Int): ShowPlaybackStats {
    val skip = context.skip
    if (skip.statsParentId != parentId) {
        skip.statsParentId = parentId
        skip.stats = PlayerShowStatsStore.get(parentId)
    }
    return skip.stats
}

private fun updateShowStats(
    context: PlayerScreenCoordinatorContext,
    parentId: Int,
    transform: (ShowPlaybackStats) -> ShowPlaybackStats,
) {
    context.skip.statsParentId = parentId
    val title = context.core.currentLoadResponse?.name
    context.skip.stats = PlayerShowStatsStore.update(parentId) { stats ->
        transform(stats).copy(title = title ?: stats.title)
    }
}

/** Series only: a movie has no "next episode" and no recurring intro. */
private fun isLearnable(context: PlayerScreenCoordinatorContext): Boolean =
    context.core.episodeQueue.size > 1 && context.core.currentEpisode?.parentId != UnknownParentId

private fun isSkipDatabaseEnabled(): Boolean {
    val appContext = CloudStreamApp.context ?: return true
    return PreferenceManager.getDefaultSharedPreferences(appContext)
        .getBoolean(appContext.getString(R.string.enable_skip_op_from_database), true)
}
