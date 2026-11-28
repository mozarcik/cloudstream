package com.lagradost.cloudstream3.tv.presentation.screens.player.skip

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount

private const val ShowStatsFolder = "tv_player_show_stats"
private const val MaxSamples = 5
/** Margin around the recorded intro starts in which "Skip intro" is offered. */
private const val IntroWindowMarginMs = 15_000L

/** A forward seek the user made near the start of an episode: where it started and how far it went. */
internal data class IntroSkipSample(
    @JsonProperty("startMs") val startMs: Long,
    @JsonProperty("lengthMs") val lengthMs: Long,
)

/**
 * What the user does in a show, learned across its episodes: how long before the end they move to
 * the next episode (credits) and how far they seek over the intro. Only the last few samples are kept.
 */
internal data class ShowPlaybackStats(
    @JsonProperty("creditsLeadMs") val creditsLeadMs: List<Long> = emptyList(),
    @JsonProperty("introSkips") val introSkips: List<IntroSkipSample> = emptyList(),
) {
    fun withCreditsLead(leadMs: Long) = copy(creditsLeadMs = (creditsLeadMs + leadMs).takeLast(MaxSamples))

    fun withIntroSkip(sample: IntroSkipSample) = copy(introSkips = (introSkips + sample).takeLast(MaxSamples))

    /** Time before the end at which the user usually leaves the episode, or null without samples. */
    fun learnedCreditsLeadMs(): Long? = creditsLeadMs.medianOrNull()

    /**
     * The intro starts at different moments but lasts about the same, so the button seeks by the
     * usual length from wherever the user is, inside a window around the recorded starts.
     */
    fun learnedIntro(): LearnedIntro? {
        if (introSkips.isEmpty()) return null
        return LearnedIntro(
            windowStartMs = (introSkips.minOf { it.startMs } - IntroWindowMarginMs).coerceAtLeast(0L),
            windowEndMs = introSkips.maxOf { it.startMs } + IntroWindowMarginMs,
            lengthMs = introSkips.map { it.lengthMs }.medianOrNull() ?: return null,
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
}
