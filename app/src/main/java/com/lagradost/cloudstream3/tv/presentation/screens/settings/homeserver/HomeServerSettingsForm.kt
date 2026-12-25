package com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.tv.presentation.focus.FocusRequestEffect
import com.lagradost.cloudstream3.tv.presentation.focus.requestFocusWithRetry
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.LocalSettingsLevelHost
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsActionRow
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsFieldRow
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsInfoParagraph
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsLevelHeader
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsRowWidget
import com.lagradost.cloudstream3.tv.presentation.theme.TvColors
import com.lagradost.cloudstream3.tv.presentation.theme.TvDimens

/** Home server: address (saved as typed), connection test and the upload switches. */
@Composable
fun HomeServerSettingsForm(onOpenLogs: () -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val urlRequester = remember { FocusRequester() }
    FocusRequestEffect(requester = urlRequester, requestKey = Unit)

    // Coming back from the logs (this level stays composed on TV): focus returns to their row.
    val isActive = LocalSettingsLevelHost.current.isActive
    val logsRequester = remember { FocusRequester() }
    var logsOpened by remember { mutableStateOf(false) }
    LaunchedEffect(isActive) { if (isActive && logsOpened) logsRequester.requestFocusWithRetry() }

    val form = rememberHomeServerFormState()

    Column(modifier = modifier.fillMaxSize()) {
        SettingsLevelHeader(title = stringResource(R.string.home_server))
        Column(
            verticalArrangement = Arrangement.spacedBy(TvDimens.SettingsItemGap),
            modifier = Modifier
                .padding(bottom = TvDimens.SettingsListTopPadding)
                .verticalScroll(rememberScrollState())
                .padding(start = TvDimens.SettingsPaneStartInset, top = TvDimens.SettingsListTopPadding),
        ) {
            SettingsFieldRow(
                label = stringResource(R.string.home_server_url),
                value = form.url,
                onValueChange = form::changeUrl,
                idleHint = stringResource(R.string.home_server_url_hint),
                focusedHint = stringResource(R.string.tv_settings_required_keyboard),
                icon = Icons.Default.Link,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
                onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                rowFocusRequester = urlRequester,
            )
            SettingsActionRow(
                title = stringResource(R.string.home_server_test),
                loading = form.testing,
                icon = Icons.Default.Refresh,
                enabled = form.canTest,
                onClick = form::test,
            )
            form.testResult?.let { ok ->
                SettingsInfoParagraph(
                    text = stringResource(if (ok) R.string.home_server_ok else R.string.home_server_unreachable),
                    color = if (ok) TvColors.Success else TvColors.ErrorText,
                )
            }
            SettingsActionRow(
                title = stringResource(R.string.home_server_sync),
                widget = SettingsRowWidget.Switch(form.sync),
                onClick = form::toggleSync,
            )
            SettingsActionRow(
                title = stringResource(R.string.home_server_auto_upload),
                widget = SettingsRowWidget.Switch(form.autoUpload),
                onClick = form::toggleAutoUpload,
            )
            SettingsActionRow(
                title = stringResource(R.string.home_server_delete_after),
                widget = SettingsRowWidget.Switch(form.deleteAfter),
                onClick = form::toggleDeleteAfter,
            )
            SettingsActionRow(
                title = stringResource(R.string.home_server_logs),
                subtitle = stringResource(R.string.home_server_logs_summary),
                widget = SettingsRowWidget.Chevron,
                onClick = {
                    logsOpened = true
                    onOpenLogs()
                },
                modifier = Modifier.focusRequester(logsRequester),
            )
        }
    }
}

/** Settings level with its own content (the form above); it has no preview pane. The phone draws its own version. */
class HomeServerSettingsScreen(
    override val id: String,
    override val title: String,
    val logsScreenId: String,
) : com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.SettingsScreen {
    override val hasCustomContent: Boolean = true

    @Composable
    override fun Content(
        modifier: Modifier,
        contentPadding: androidx.compose.foundation.layout.PaddingValues,
        isPreview: Boolean,
        onBack: () -> Unit,
        onDataChanged: (String) -> Unit,
    ) {
        if (isPreview) return
        val host = LocalSettingsLevelHost.current
        HomeServerSettingsForm(
            onOpenLogs = { host.openScreen(logsScreenId) },
            modifier = modifier,
        )
    }
}
