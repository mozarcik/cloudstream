package com.lagradost.cloudstream3.tv.presentation.screens.home

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.tv.compat.home.HomeSourceSelectionRepository
import com.lagradost.cloudstream3.tv.compat.home.SourceRepository
import kotlinx.coroutines.delay

data class HomeInitialSourceSelection(
    val source: MainAPI?,
)

/**
 * Picks the home source on start: the saved one as soon as its plugin is loaded. Plugins load in
 * parallel, so the list grows one provider at a time; falling back to the first source happens only
 * once all plugins are loaded (or after [pollAttempts] x [pollDelayMs]).
 */
class HomeSourceBootstrapper(
    private val sourceSelectionRepository: HomeSourceSelectionRepository,
    private val arePluginsLoaded: () -> Boolean = SourceRepository::arePluginsLoaded,
    private val pollAttempts: Int = 150,
    private val pollDelayMs: Long = 100L,
) {
    suspend fun awaitInitialSelection(): HomeInitialSourceSelection {
        val savedSourceName = sourceSelectionRepository.getSelectedSourceName()

        repeat(pollAttempts) {
            resolveImmediateHomeSelection(
                availableSources = SourceRepository.getAvailableApis(),
                savedSourceName = savedSourceName,
                pluginsLoaded = arePluginsLoaded(),
            )?.let { selectedSource ->
                return HomeInitialSourceSelection(source = selectedSource)
            }

            delay(pollDelayMs)
        }

        return HomeInitialSourceSelection(
            source = SourceRepository.getAvailableApis().firstOrNull(),
        )
    }
}

/** Null means: wait, the saved source may still be loading. */
internal fun resolveImmediateHomeSelection(
    availableSources: List<MainAPI>,
    savedSourceName: String?,
    pluginsLoaded: Boolean,
): MainAPI? {
    if (availableSources.isEmpty()) return null
    if (savedSourceName.isNullOrBlank()) return availableSources.first()

    availableSources.firstOrNull { source -> source.name == savedSourceName }?.let { source ->
        return source
    }

    return if (pluginsLoaded) availableSources.first() else null
}
