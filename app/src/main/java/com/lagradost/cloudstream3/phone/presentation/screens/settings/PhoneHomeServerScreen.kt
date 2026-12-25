package com.lagradost.cloudstream3.phone.presentation.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.phone.presentation.common.navBarBottom
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneColors
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneDimens
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneShapes
import com.lagradost.cloudstream3.phone.presentation.theme.PhoneText
import com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver.rememberHomeServerFormState

/** Home server: address (saved as typed), connection test, the switches and the way to the connection logs. */
@Composable
internal fun PhoneHomeServerScreen(title: String, onBack: () -> Unit, onOpenLogs: () -> Unit, modifier: Modifier = Modifier) {
    val form = rememberHomeServerFormState()
    val focusManager = LocalFocusManager.current

    Column(modifier.fillMaxSize().background(PhoneColors.Ground).statusBarsPadding().imePadding()) {
        LevelHeader(title, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = PhoneDimens.ScreenPadding, end = PhoneDimens.ScreenPadding, top = 8.dp, bottom = PhoneDimens.ScreenPadding + navBarBottom()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = form.url,
                onValueChange = form::changeUrl,
                label = { Text(stringResource(R.string.home_server_url)) },
                placeholder = { Text(stringResource(R.string.home_server_url_hint)) },
                supportingText = form.testResult?.let { ok ->
                    {
                        Text(
                            stringResource(if (ok) R.string.home_server_ok else R.string.home_server_unreachable),
                            color = if (ok) PhoneColors.Success else PhoneColors.Danger,
                        )
                    }
                },
                isError = form.testResult == false,
                singleLine = true,
                textStyle = PhoneText.Row,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                shape = PhoneShapes.Poster,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    focusManager.clearFocus()
                    form.test()
                },
                enabled = form.canTest,
                modifier = Modifier.fillMaxWidth().heightIn(min = PhoneDimens.ButtonHeight).padding(bottom = 8.dp),
            ) {
                if (form.testing) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp, color = PhoneColors.Text2)
                Text(stringResource(R.string.home_server_test), style = PhoneText.Button)
            }
            SwitchRow(stringResource(R.string.home_server_sync), form.sync, form::toggleSync)
            SwitchRow(stringResource(R.string.home_server_auto_upload), form.autoUpload, form::toggleAutoUpload)
            SwitchRow(stringResource(R.string.home_server_delete_after), form.deleteAfter, form::toggleDeleteAfter)
            FormRow(Modifier.clickable(role = Role.Button, onClick = onOpenLogs)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.home_server_logs), style = PhoneText.Row, color = PhoneColors.Text)
                    Text(stringResource(R.string.home_server_logs_summary), style = PhoneText.Meta, color = PhoneColors.Text2)
                }
                Icon(Icons.Default.ChevronRight, null, tint = PhoneColors.Label)
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onToggle: () -> Unit) {
    FormRow(Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() })) {
        Text(title, style = PhoneText.Row, color = PhoneColors.Text, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Same card as the rows of the data driven levels; [action] is applied inside its shape. */
@Composable
private fun FormRow(action: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(PhoneShapes.Card).background(PhoneColors.Sheet).then(action)
            .heightIn(min = PhoneDimens.RowHeight).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}
