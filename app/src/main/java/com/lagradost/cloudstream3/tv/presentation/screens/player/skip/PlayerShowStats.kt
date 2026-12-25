package com.lagradost.cloudstream3.tv.presentation.screens.player.skip

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import kotlin.math.abs

private const val ShowStatsFolder = "tv_player_show_stats"
private const val MaxSamples = 5
/** Margin around the recorded intro starts in which "Skip intro" is offered. */
private const val IntroWindowMarginMs = 15_000L
/** Two seeks count as the same intro when their starts and lengths are this close. */
private const val IntroSimilarStartMs = 2 * 60_000L
private const val IntroSimilarLengthMs = 15_000L
/** Seeks in this many different episodes are needed before "Skip intro" is offered. */
private const val IntroMinEpisodes = 2

/** A forward seek the user made near the start of an episode: where it started and how far it went. */
internal data class IntroSkipSample(
    @JsonProperty("startMs") val startMs: Long,
    @JsonProperty("lengthMs") val lengthMs: Long,
    /** Null in samples stored before it was recorded; all of those count as one episode. */
    @JsonProperty("episodeId") val episodeId: Int? = null,
) {
    fun isSimilarTo(other: IntroSkipSample) =
        abs(startMs - other.startMs) <= IntroSimilarStartMs && abs(lengthMs - other.lengthMs) <= IntroSimilarLengthMs
}

/**
 * What the user does in a show, learned across its episodes: how long before the end they move to
 * the next episode (credits) and how far they seek over the intro. Only the last few samples are kept.
 */
internal data class ShowPlaybackStats(
    @JsonProperty("creditsLeadMs") val creditsLeadMs: List<Long> = emptyList(),
    @JsonProperty("introSkips") val introSkips: List<IntroSkipSample> = emptyList(),
    /** Show name for the list in Settings. */
    @JsonProperty("title") val title: String? = null,
) {
    fun withCreditsLead(leadMs: Long) = copy(creditsLeadMs = (creditsLeadMs + leadMs).takeLast(MaxSamples))

    fun withIntroSkip(sample: IntroSkipSample) = copy(introSkips = (introSkips + sample).takeLast(MaxSamples))

    /** Time before the end at which the user usually leaves the episode, or null without samples. */
    fun learnedCreditsLeadMs(): Long? = creditsLeadMs.medianOrNull()

    /**
     * The intro starts at different moments but lasts about the same, so the button seeks by the
     * usual length from wherever the user is, inside a window around the recorded starts.
     * A single seek may be anything, so it takes similar seeks in [IntroMinEpisodes] episodes;
     * the newest such group wins.
     */
    fun learnedIntro(): LearnedIntro? {
        val similar = introSkips.asReversed()
            .map { anchor -> introSkips.filter { it.isSimilarTo(anchor) } }
            .firstOrNull { group -> group.distinctBy { it.episodeId }.size >= IntroMinEpisodes }
            ?: return null
        return LearnedIntro(
            windowStartMs = (similar.minOf { it.startMs } - IntroWindowMarginMs).coerceAtLeast(0L),
            windowEndMs = similar.maxOf { it.startMs } + IntroWindowMarginMs,
            lengthMs = similar.map { it.lengthMs }.medianOrNull() ?: return null,
        )
    }
}

internal data class LearnedIntro(
    val windowStartMs: Long,
    val windowEndMs: Long,
    val lengthMs: Long,
)

private fun List<Long>.medianOrNull(): Long? {
    if (isEmpty()) return null
    val sorted = sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}

/** Server library items without a show id all get this one, so nothing is learned for it. */
internal const val UnknownParentId = 0

/** Per show (parent id) and per account, next to the other player keys. */
internal object PlayerShowStatsStore {
    private val folder get() = "$currentAccount/$ShowStatsFolder"

    fun get(parentId: Int): ShowPlaybackStats =
        runCatching { getKey<ShowPlaybackStats>(folder, parentId.toString()) }.getOrNull() ?: ShowPlaybackStats()

    fun update(parentId: Int, transform: (ShowPlaybackStats) -> ShowPlaybackStats): ShowPlaybackStats {
        val updated = transform(get(parentId))
        setKey(folder, parentId.toString(), updated)
        return updated
    }

    /** Every show with something stored, keyed by parent id. */
    fun all(): Map<Int, ShowPlaybackStats> =
        getKeys(folder).orEmpty()
            .mapNotNull { key -> key.substringAfterLast('/').toIntOrNull() }
            .filter { parentId -> parentId != UnknownParentId }
            .associateWith(::get)

    fun remove(parentId: Int) = removeKey(folder, parentId.toString())
}
