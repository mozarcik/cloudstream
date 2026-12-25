package com.lagradost.cloudstream3.tv.presentation.screens.player.skip

import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.mapper
import com.lagradost.cloudstream3.tv.presentation.screens.player.catalog.PreferredLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShowPlaybackStatsTest {
    @Test
    fun `credits lead is the median of the last five samples`() {
        val stats = listOf(10L, 90L, 80L, 85L, 95L, 100L)
            .fold(ShowPlaybackStats()) { acc, lead -> acc.withCreditsLead(lead) }
        assertEquals(listOf(90L, 80L, 85L, 95L, 100L), stats.creditsLeadMs)
        assertEquals(90L, stats.learnedCreditsLeadMs())
    }

    @Test
    fun `learned intro spans the recorded starts with a margin and uses the median length`() {
        val stats = ShowPlaybackStats()
            .withIntroSkip(IntroSkipSample(startMs = 60_000L, lengthMs = 88_000L, episodeId = 1))
            .withIntroSkip(IntroSkipSample(startMs = 100_000L, lengthMs = 92_000L, episodeId = 2))
            .withIntroSkip(IntroSkipSample(startMs = 5_000L, lengthMs = 90_000L, episodeId = 3))
        val intro = stats.learnedIntro()!!
        assertEquals(0L, intro.windowStartMs)
        assertEquals(115_000L, intro.windowEndMs)
        assertEquals(90_000L, intro.lengthMs)
    }

    @Test
    fun `intro needs similar skips in two episodes`() {
        val first = IntroSkipSample(startMs = 60_000L, lengthMs = 90_000L, episodeId = 1)
        val once = ShowPlaybackStats().withIntroSkip(first)
        assertNull(once.learnedIntro())
        assertNull(once.withIntroSkip(first).learnedIntro())
        assertNull(once.withIntroSkip(first.copy(lengthMs = 120_000L, episodeId = 2)).learnedIntro())
        assertNull(once.withIntroSkip(first.copy(startMs = 400_000L, episodeId = 2)).learnedIntro())
        assertEquals(90_000L, once.withIntroSkip(first.copy(episodeId = 2)).learnedIntro()?.lengthMs)
    }

    @Test
    fun `empty stats learn nothing`() {
        assertNull(ShowPlaybackStats().learnedIntro())
        assertNull(ShowPlaybackStats().learnedCreditsLeadMs())
    }

    @Test
    fun `stored values survive a json round trip`() {
        val stats = ShowPlaybackStats(creditsLeadMs = listOf(90_000L), introSkips = listOf(IntroSkipSample(1L, 2L)))
        assertEquals(stats, mapper.readValue<ShowPlaybackStats>(mapper.writeValueAsString(stats)))
        val link = PreferredLink(source = "Vidoza", quality = 1080, domain = "vidoza.net")
        assertEquals(link, mapper.readValue<PreferredLink>(mapper.writeValueAsString(link)))
    }
}
