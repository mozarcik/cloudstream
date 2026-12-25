package com.lagradost.cloudstream3.phone.presentation.screens.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.phone.presentation.common.navBarBottom
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneColors
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneDimens
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneShapes
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneText
import com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver.HomeServerLogDetails
import com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver.HomeServerLogRow
import com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver.HomeServerLogsViewModel
import com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver.LogOutcome
import com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver.LogSection

/** Requests sent to the home server in the last 24 h; export and clear are in the header. */
@Composable
internal fun PhoneHomeServerLogsScreen(title: String, onBack: () -> Unit, onOpen: (Long) -> Unit, modifier: Modifier = Modifier) {
    val vm: HomeServerLogsViewModel = viewModel()
    val rows by vm.rows.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    // A generic type: with a JSON one the system would add ".json" to the ".har" name.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }

    Column(modifier.fillMaxSize().background(PhoneColors.Ground).statusBarsPadding()) {
        LevelHeader(title, onBack, actions = {
            val enabled = !rows.isNullOrEmpty()
            val colors = IconButtonDefaults.iconButtonColors(contentColor = PhoneColors.Text, disabledContentColor = PhoneColors.Label.copy(alpha = 0.5f))
            IconButton(
                onClick = {
                    try {
                        picker.launch(vm.suggestedFileName())
                    } catch (_: ActivityNotFoundException) {
                        vm.exportToDownloads()
                    }
                },
                enabled = enabled,
                colors = colors,
            ) { Icon(Icons.Default.Save, stringResource(R.string.home_server_logs_export)) }
            IconButton(onClick = { confirmClear = true }, enabled = enabled, colors = colors) {
                Icon(Icons.Default.Delete, stringResource(R.string.home_server_logs_clear))
            }
        })
        val shown = rows
        when {
            shown == null -> Unit
            shown.isEmpty() -> EmptyLogs()
            else -> LazyColumn(
                contentPadding = PaddingValues(start = PhoneDimens.ScreenPadding, end = PhoneDimens.ScreenPadding, top = 8.dp, bottom = PhoneDimens.ScreenPadding + navBarBottom()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown, key = { it.id }) { row -> LogCard(row, onClick = { onOpen(row.id) }) }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = PhoneColors.Sheet,
            title = { Text(stringResource(R.string.home_server_logs_clear), style = PhoneText.Section, color = PhoneColors.Text) },
            text = { Text(stringResource(R.string.home_server_logs_clear_message), style = PhoneText.Body, color = PhoneColors.Body) },
            confirmButton = {
                TextButton({ confirmClear = false; vm.clear() }) { Text(stringResource(R.string.delete), style = PhoneText.Button, color = PhoneColors.Danger) }
            },
            dismissButton = {
                TextButton({ confirmClear = false }) { Text(stringResource(R.string.cancel), style = PhoneText.Button, color = PhoneColors.Text) }
            },
        )
    }
}

/** Request and response of one entry in two tabs; the texts can be selected and copied. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhoneHomeServerLogDetailsScreen(title: String, entryId: Long, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val vm: HomeServerLogsViewModel = viewModel()
    val details by remember(vm, entryId) { vm.details(entryId) }.collectAsStateWithLifecycle(HomeServerLogDetails())
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier.fillMaxSize().background(PhoneColors.Ground).statusBarsPadding()) {
        LevelHeader(title, onBack)
        val shown = details
        if (shown == null) {
            Text(stringResource(R.string.home_server_logs_gone), style = PhoneText.Body, color = PhoneColors.Text2, modifier = Modifier.padding(PhoneDimens.ScreenPadding))
            return@Column
        }
        shown.row?.let { LogSummary(it, Modifier.padding(horizontal = PhoneDimens.ScreenPadding, vertical = 8.dp)) }
        PrimaryTabRow(selectedTabIndex = tab, containerColor = PhoneColors.Ground) {
            listOf(R.string.home_server_logs_request, R.string.home_server_logs_response).forEachIndexed { index, label ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    text = { Text(stringResource(label), style = PhoneText.Button) },
                    unselectedContentColor = PhoneColors.Text2,
                )
            }
        }
        // A new scroll state per tab, so each starts at the top.
        key(tab) { LogSections(if (tab == 0) shown.request else shown.response) }
    }
}

@Composable
private fun EmptyLogs() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.home_server_logs_empty), style = PhoneText.Section, color = PhoneColors.Text)
        Text(stringResource(R.string.home_server_logs_empty_message), style = PhoneText.Body, color = PhoneColors.Text2)
    }
}

@Composable
private fun LogCard(row: HomeServerLogRow, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = PhoneShapes.Card,
        colors = CardDefaults.cardColors(containerColor = PhoneColors.Sheet),
        modifier = Modifier.fillMaxWidth(),
    ) {
        LogSummary(row, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), maxTitleLines = 2)
    }
}

/** Status code, method with the path, and time / duration / sizes / error. */
@Composable
private fun LogSummary(row: HomeServerLogRow, modifier: Modifier = Modifier, maxTitleLines: Int = Int.MAX_VALUE) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.widthIn(min = 34.dp)) { Text(row.status, style = PhoneText.Row, color = row.outcome.color()) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.title, style = PhoneText.Row, color = PhoneColors.Text, maxLines = maxTitleLines, overflow = TextOverflow.Ellipsis)
            Text(row.summary, style = PhoneText.Meta, color = PhoneColors.Text2)
        }
    }
}

@Composable
private fun LogSections(sections: List<LogSection>) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = PhoneDimens.ScreenPadding, end = PhoneDimens.ScreenPadding, top = 16.dp, bottom = PhoneDimens.ScreenPadding + navBarBottom()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        sections.forEach { section ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(section.title, style = PhoneText.Button, color = PhoneColors.Text)
                Box(Modifier.fillMaxWidth().background(PhoneColors.Sheet, PhoneShapes.Poster).padding(12.dp)) {
                    SelectionContainer {
                        Text(section.text, style = PhoneText.Meta.copy(fontFamily = FontFamily.Monospace), color = PhoneColors.Body)
                    }
                }
            }
        }
    }
}

private fun LogOutcome.color(): Color = when (this) {
    LogOutcome.Running -> PhoneColors.Text2
    LogOutcome.Success -> PhoneColors.Success
    LogOutcome.Failure -> PhoneColors.Danger
}
