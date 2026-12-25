package com.lagradost.cloudstream3.tv.presentation.screens.settings.learnedskips

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.tv.presentation.focus.requestFocusWithRetry
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.LocalSettingsLevelHost
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsActionRow
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsLevelHeader
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsScreen
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsTextBlock
import com.lagradost.cloudstream3.tv.presentation.theme.TvDimens
import kotlinx.coroutines.delay

private const val ConfirmTimeoutMs = 5_000L

private val LevelPadding = PaddingValues(
    start = TvDimens.SettingsPaneStartInset,
    end = TvDimens.SettingsDp24,
    top = TvDimens.SettingsDp4,
    bottom = TvDimens.SettingsListTopPadding,
)

/** Shows with a learned intro or credits; OK twice on a show forgets what was learned for it. */
class LearnedSkipsScreen(override val id: String, override val title: String) : SettingsScreen {
    override val hasCustomContent: Boolean = true

    @Composable
    override fun Content(
        modifier: Modifier,
        contentPadding: PaddingValues,
        isPreview: Boolean,
        onBack: () -> Unit,
        onDataChanged: (String) -> Unit,
    ) {
        if (isPreview) return
        val viewModel: LearnedSkipsViewModel = viewModel()
        val rows by viewModel.rows.collectAsStateWithLifecycle()
        val takeFocus = LocalSettingsLevelHost.current.isActive
        // The player changes the data while Settings is not shown.
        LaunchedEffect(viewModel) { viewModel.load() }
        LearnedSkips(
            title = title,
            rows = rows,
            takeFocus = takeFocus,
            onRemove = viewModel::remove,
            modifier = modifier,
        )
    }
}

@Composable
private fun LearnedSkips(
    title: String,
    rows: List<LearnedSkipRow>?,
    takeFocus: Boolean,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    var focusId by remember { mutableStateOf<Int?>(null) }
    var confirmId by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(confirmId) {
        if (confirmId != null) {
            delay(ConfirmTimeoutMs)
            confirmId = null
        }
    }
    val targetId = rows?.firstOrNull { it.parentId == focusId }?.parentId ?: rows?.firstOrNull()?.parentId
    // Again after a removal: the focused row is gone.
    LaunchedEffect(takeFocus, rows?.size) {
        if (takeFocus && targetId != null) focusRequester.requestFocusWithRetry()
    }

    Column(modifier.fillMaxSize()) {
        SettingsLevelHeader(title, description = stringResource(R.string.tv_learned_skips_description))
        when {
            rows == null -> Unit
            // Focusable, so that Back and Left keep working on an empty list.
            rows.isEmpty() -> SettingsTextBlock(
                text = stringResource(R.string.tv_learned_skips_empty),
                requestInitialFocus = takeFocus,
                modifier = Modifier.padding(LevelPadding),
            )
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(TvDimens.SettingsItemGap),
                contentPadding = LevelPadding,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(rows, key = { it.parentId }) { row ->
                    val confirming = confirmId == row.parentId
                    SettingsActionRow(
                        title = row.title ?: stringResource(R.string.tv_learned_skips_unknown_show),
                        subtitle = if (confirming) stringResource(R.string.tv_learned_skips_confirm) else row.summary(),
                        destructive = confirming,
                        onClick = {
                            if (confirming) {
                                val index = rows.indexOf(row)
                                focusId = (rows.getOrNull(index + 1) ?: rows.getOrNull(index - 1))?.parentId
                                confirmId = null
                                onRemove(row.parentId)
                            } else {
                                focusId = row.parentId
                                confirmId = row.parentId
                            }
                        },
                        modifier = if (row.parentId == targetId) Modifier.focusRequester(focusRequester) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun LearnedSkipRow.summary(): String {
    val intro = when {
        introLengthMs != null -> stringResource(R.string.tv_learned_skips_intro, formatTime(introLengthMs))
        introPending -> stringResource(R.string.tv_learned_skips_intro_pending)
        else -> null
    }
    val credits = creditsLeadMs?.let { stringResource(R.string.tv_learned_skips_credits, formatTime(it)) }
    return listOfNotNull(intro, credits).joinToString(" · ")
}

private fun formatTime(millis: Long): String = DateUtils.formatElapsedTime(millis / 1000)
