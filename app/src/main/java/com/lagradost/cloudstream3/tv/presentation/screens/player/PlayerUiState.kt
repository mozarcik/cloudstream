package com.lagradost.cloudstream3.tv.presentation.screens.player

import androidx.compose.runtime.Immutable
import com.lagradost.cloudstream3.tv.presentation.common.TvErrorUiModel
import com.lagradost.cloudstream3.utils.ExtractorLink

@Immutable
data class TvPlayerMetadata(
    val title: String,
    val subtitle: String,
    val backdropUri: String?,
    val year: Int? = null,
    val apiName: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val isEpisodeBased: Boolean = false,
) {
    companion object {
        val Empty = TvPlayerMetadata(
            title = "",
            subtitle = "",
            backdropUri = null,
        )
    }
}

/** The episode after the current one (Up next card and the "Next" control). */
@Immutable
data class TvPlayerUpNext(
    val label: String?,
    val title: String?,
    val description: String?,
    val posterUri: String?,
)

/** What a "Skip …" chip does when the user presses OK on it. */
sealed interface TvPlayerSkipAction {
    data class SeekTo(val positionMs: Long) : TvPlayerSkipAction
    /** Learned intro: its start moves between episodes, its length does not. */
    data class SeekBy(val deltaMs: Long) : TvPlayerSkipAction
    data object NextEpisode : TvPlayerSkipAction
}

/** A "Skip …" chip shown while the position is inside [startMs, endMs). */
@Immutable
data class TvPlayerSkipSegment(
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val action: TvPlayerSkipAction,
)

@Immutable
data class TvPlayerSkipHints(
    val segments: List<TvPlayerSkipSegment> = emptyList(),
    /** Credits start (database stamp or learned), as time before the end: prefetches the next episode earlier. */
    val creditsLeadMs: Long? = null,
)

sealed interface TvPlayerUiState {
    @Immutable
    data class LoadingSources(
        val metadata: TvPlayerMetadata,
        val loadedSources: Int,
        val canSkip: Boolean,
        val useBlackBackground: Boolean = false,
    ) : TvPlayerUiState

    data class Ready(
        val metadata: TvPlayerMetadata,
        val link: ExtractorLink,
        val episodeId: Int = -1,
        val resumePositionMs: Long = 0L,
        val hasNextEpisode: Boolean = false,
        val upNext: TvPlayerUpNext? = null,
        val skipHints: TvPlayerSkipHints = TvPlayerSkipHints(),
    ) : TvPlayerUiState

    @Immutable
    data class Error(
        val metadata: TvPlayerMetadata,
        val error: TvErrorUiModel,
    ) : TvPlayerUiState
}
