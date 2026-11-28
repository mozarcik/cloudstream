package com.lagradost.cloudstream3.tv.presentation.screens.player.overlay

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.lagradost.cloudstream3.tv.presentation.screens.player.TvPlayerSkipSegment
import com.lagradost.cloudstream3.tv.presentation.theme.TvShapes
import com.lagradost.cloudstream3.tv.presentation.theme.TvTextStyles
import androidx.compose.foundation.background
import kotlinx.coroutines.delay

/**
 * "Skip intro" / "Skip recap" / "Next episode" chip while the position is inside a segment. It takes
 * no focus (left/right keep seeking): the player root handles OK (skip) and Back (hide) while it is
 * on screen, so it is drawn in the focused style.
 */
@Composable
internal fun PlayerSkipLayer(
    segments: List<TvPlayerSkipSegment>,
    episodeId: Int,
    exoPlayer: ExoPlayer,
    suppressed: Boolean,
    dismissedStarts: Set<Long>,
    onActiveChanged: (TvPlayerSkipSegment?) -> Unit,
    onEpisodeChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(episodeId) { onEpisodeChanged() }
    // Only the segment the position is in is state, so this recomposes on entering/leaving a segment.
    val inside by produceState<TvPlayerSkipSegment?>(null, exoPlayer, segments) {
        while (true) {
            val positionMs = exoPlayer.currentPosition
            value = segments.firstOrNull { segment -> positionMs >= segment.startMs && positionMs < segment.endMs }
            delay(500)
        }
    }
    val active = inside?.takeIf { segment -> !suppressed && segment.startMs !in dismissedStarts }
    LaunchedEffect(active) { onActiveChanged(active) }
    DisposableEffect(Unit) { onDispose { onActiveChanged(null) } }
    if (active == null) return

    Text(
        text = "${active.label}  ›",
        style = TvTextStyles.ButtonLarge,
        color = MaterialTheme.colorScheme.inverseOnSurface,
        modifier = modifier
            .background(MaterialTheme.colorScheme.inverseSurface, TvShapes.Pill)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    )
}
