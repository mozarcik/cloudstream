package com.lagradost.cloudstream3.tv.presentation.screens.player

import com.lagradost.cloudstream3.ui.result.ResultEpisode

private const val NextEpisodePrefetchThresholdPercent = 85L

internal fun resolveNextEpisodeIndex(
    currentEpisodeIndex: Int,
    totalEpisodes: Int,
): Int? {
    if (currentEpisodeIndex < 0 || currentEpisodeIndex >= totalEpisodes - 1) {
        return null
    }
    return currentEpisodeIndex + 1
}

internal fun resolveEpisodeMetadata(
    baseMetadata: TvPlayerMetadata,
    episode: ResultEpisode?,
): TvPlayerMetadata {
    val resolvedSeason = episode?.season?.takeIf { season -> season > 0 }
    val resolvedEpisode = episode?.episode?.takeIf { episodeNumber -> episodeNumber > 0 }
    val resolvedEpisodeTitle = episode?.name
        ?.takeIf { name ->
            name.isNotBlank() && !name.equals(baseMetadata.title, ignoreCase = true)
        }

    return baseMetadata.copy(
        season = resolvedSeason,
        episode = resolvedEpisode,
        episodeTitle = resolvedEpisodeTitle,
    )
}

/** From 85 %, or earlier when the learned credits start is known ([learnedLeadMs] before the end), never before 50 %. */
internal fun shouldPrefetchNextEpisode(
    positionMs: Long,
    durationMs: Long,
    learnedLeadMs: Long? = null,
): Boolean {
    if (durationMs <= 0L) return false
    val position = positionMs.coerceAtLeast(0L)
    if (position * 100L / durationMs >= NextEpisodePrefetchThresholdPercent) return true
    return learnedLeadMs != null && position * 2 >= durationMs && durationMs - position <= learnedLeadMs
}

internal fun ResultEpisode.toTvPlayerUpNext(): TvPlayerUpNext {
    val seasonNumber = season?.takeIf { it > 0 }
    val episodeNumber = episode.takeIf { it > 0 }
    val label = when {
        seasonNumber != null && episodeNumber != null -> "S$seasonNumber:E$episodeNumber"
        episodeNumber != null -> "E$episodeNumber"
        else -> null
    }
    return TvPlayerUpNext(
        label = label,
        title = name?.takeIf { it.isNotBlank() },
        description = description?.takeIf { it.isNotBlank() },
        posterUri = poster?.takeIf { it.isNotBlank() },
    )
}
