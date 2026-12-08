package com.lagradost.cloudstream3.tv.presentation.screens.home

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.TvType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeSourceBootstrapperTest {
    @Test
    fun `resolveImmediateHomeSelection waits for saved source while plugins are loading`() {
        val firstLoaded = testSource("Local")

        val selectedSource = resolveImmediateHomeSelection(
            availableSources = listOf(firstLoaded),
            savedSourceName = "Simkl",
            pluginsLoaded = false
        )

        assertNull(selectedSource)
    }

    @Test
    fun `resolveImmediateHomeSelection falls back to first source once plugins are loaded`() {
        val local = testSource("Local")
        val simkl = testSource("Simkl")

        val selectedSource = resolveImmediateHomeSelection(
            availableSources = listOf(local, simkl),
            savedSourceName = "Trakt",
            pluginsLoaded = true
        )

        assertEquals(local, selectedSource)
    }

    @Test
    fun `resolveImmediateHomeSelection returns first source when nothing is saved`() {
        val local = testSource("Local")

        val selectedSource = resolveImmediateHomeSelection(
            availableSources = listOf(local),
            savedSourceName = null,
            pluginsLoaded = false
        )

        assertEquals(local, selectedSource)
    }

    @Test
    fun `resolveImmediateHomeSelection returns saved source when multiple sources are available`() {
        val local = testSource("Local")
        val simkl = testSource("Simkl")

        val selectedSource = resolveImmediateHomeSelection(
            availableSources = listOf(local, simkl),
            savedSourceName = "Simkl",
            pluginsLoaded = false
        )

        assertEquals(simkl, selectedSource)
    }

    @Test
    fun `resolveImmediateHomeSelection returns null when saved source is unavailable among many sources`() {
        val local = testSource("Local")
        val simkl = testSource("Simkl")

        val selectedSource = resolveImmediateHomeSelection(
            availableSources = listOf(local, simkl),
            savedSourceName = "Trakt",
            pluginsLoaded = false
        )

        assertNull(selectedSource)
    }

    private fun testSource(name: String): MainAPI {
        return object : MainAPI() {
            override var name = name
            override val supportedTypes = emptySet<TvType>()
            override var lang = ""
            override val hasMainPage = true
        }
    }
}
