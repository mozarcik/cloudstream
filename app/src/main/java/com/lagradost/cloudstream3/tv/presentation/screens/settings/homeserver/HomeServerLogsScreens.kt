package com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.tv.presentation.focus.requestFocusWithRetry
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.LocalSettingsLevelHost
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsActionRow
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsLevelHeader
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsListRow
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsMessageBlock
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsRowWidget
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsScreen
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsTextBlock
import com.lagradost.cloudstream3.tv.presentation.theme.TvColors
import com.lagradost.cloudstream3.tv.presentation.theme.TvDimens
import com.lagradost.cloudstream3.tv.presentation.theme.TvTextStyles
import kotlinx.coroutines.delay

private const val ConfirmTimeoutMs = 5_000L

private val LevelPadding = PaddingValues(
    start = TvDimens.SettingsPaneStartInset,
    end = TvDimens.SettingsDp24,
    top = TvDimens.SettingsDp4,
    bottom = TvDimens.SettingsListTopPadding,
)

/** Requests sent to the home server in the last 24 h: export, clear and the list. The phone draws its own version. */
class HomeServerLogsScreen(override val id: String, override val title: String) : SettingsScreen {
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
        val viewModel: HomeServerLogsViewModel = viewModel()
        val rows by viewModel.rows.collectAsStateWithLifecycle()
        val host = LocalSettingsLevelHost.current
        HomeServerLogs(
            title = title,
            rows = rows,
            takeFocus = host.isActive,
            onExport = viewModel::exportToDownloads,
            onClear = viewModel::clear,
            onOpen = { host.openScreen("$id/$it") },
            modifier = modifier,
        )
    }
}

/** Request and response of one entry of [HomeServerLogsScreen]. */
class HomeServerLogDetailsScreen(
    override val id: String,
    override val title: String,
    val entryId: Long,
) : SettingsScreen {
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
        val viewModel: HomeServerLogsViewModel = viewModel()
        val details by remember(viewModel, entryId) { viewModel.details(entryId) }
            .collectAsStateWithLifecycle(HomeServerLogDetails())
        HomeServerLogDetailsContent(
            title = title,
            details = details,
            modifier = modifier,
        )
    }
}

@Composable
internal fun HomeServerLogs(
    title: String,
    rows: List<HomeServerLogRow>?,
    takeFocus: Boolean,
    onExport: () -> Unit,
    onClear: () -> Unit,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    var openedId by remember { mutableStateOf<Long?>(null) }
    // The row to focus when the level is shown: the entry the user comes back from, else the first row.
    val focusId = openedId?.takeIf { id -> rows.orEmpty().any { it.id == id } }
    LaunchedEffect(takeFocus) { if (takeFocus) focusRequester.requestFocusWithRetry() }

    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(confirmClear) {
        if (confirmClear) {
            delay(ConfirmTimeoutMs)
            confirmClear = false
        }
    }

    Column(modifier.fillMaxSize()) {
        SettingsLevelHeader(title)
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(TvDimens.SettingsItemGap),
            contentPadding = LevelPadding,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "export") {
                SettingsActionRow(
                    title = stringResource(R.string.home_server_logs_export),
                    icon = Icons.Default.Save,
                    enabled = !rows.isNullOrEmpty(),
                    onClick = onExport,
                    modifier = if (focusId == null) Modifier.focusRequester(focusRequester) else Modifier,
                )
            }
            item(key = "clear") {
                SettingsActionRow(
                    title = stringResource(if (confirmClear) R.string.home_server_logs_clear_confirm else R.string.home_server_logs_clear),
                    icon = Icons.Default.Delete,
                    enabled = !rows.isNullOrEmpty(),
                    destructive = confirmClear,
                    onClick = {
                        if (confirmClear) onClear()
                        confirmClear = !confirmClear
                    },
                )
            }
            if (rows != null && rows.isEmpty()) {
                item(key = "empty") {
                    SettingsMessageBlock(
                        title = stringResource(R.string.home_server_logs_empty),
                        message = stringResource(R.string.home_server_logs_empty_message),
                    )
                }
            }
            items(rows.orEmpty(), key = { it.id }) { row ->
                LogRow(
                    row = row,
                    onClick = {
                        openedId = row.id
                        onOpen(row.id)
                    },
                    modifier = if (row.id == focusId) Modifier.focusRequester(focusRequester) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun LogRow(row: HomeServerLogRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SettingsListRow(
        title = row.title,
        summary = row.summary,
        onClick = onClick,
        leading = {
            Text(
                text = row.status,
                style = TvTextStyles.SettingsItemSummary,
                color = when (row.outcome) {
                    LogOutcome.Running -> TvColors.Text
                    LogOutcome.Success -> TvColors.Success
                    LogOutcome.Failure -> TvColors.Danger
                },
            )
        },
        widget = SettingsRowWidget.Chevron,
        modifier = modifier,
    )
}

@Composable
internal fun HomeServerLogDetailsContent(
    title: String,
    details: HomeServerLogDetails?,
    modifier: Modifier = Modifier,
) {
    var showResponse by rememberSaveable { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocusWithRetry() }

    Column(modifier.fillMaxSize()) {
        SettingsLevelHeader(title)
        Column(
            verticalArrangement = Arrangement.spacedBy(TvDimens.SettingsItemGap),
            modifier = Modifier.padding(LevelPadding),
        ) {
            if (details == null) {
                SettingsMessageBlock(stringResource(R.string.home_server_logs_gone))
                return@Column
            }
            SettingsActionRow(
                title = stringResource(R.string.home_server_logs_request),
                widget = SettingsRowWidget.Radio(!showResponse),
                onClick = { showResponse = false },
                modifier = Modifier.focusRequester(focusRequester),
            )
            SettingsActionRow(
                title = stringResource(R.string.home_server_logs_response),
                widget = SettingsRowWidget.Radio(showResponse),
                onClick = { showResponse = true },
            )
            // A new block per tab, so each starts scrolled to the top.
            key(showResponse) {
                SettingsTextBlock(
                    text = remember(details, showResponse) {
                        (if (showResponse) details.response else details.request).joinToString("\n\n") { "${it.title.uppercase()}\n${it.text}" }
                    },
                    requestInitialFocus = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
