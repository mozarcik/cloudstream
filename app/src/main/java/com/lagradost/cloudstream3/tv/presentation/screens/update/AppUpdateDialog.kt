package com.lagradost.cloudstream3.tv.presentation.screens.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.tv.compat.TvAppUpdates
import com.lagradost.cloudstream3.tv.presentation.common.TvConfirmDialog

/**
 * App update found by [TvAppUpdates] (automatic check on start or Settings > Updates).
 * Update / Skip this update (automatic check) or Cancel (check from Settings); Back closes it.
 */
@Composable
fun AppUpdateDialogHost() {
    val pending by TvAppUpdates.pending.collectAsState()
    val update = pending ?: return
    val context = LocalContext.current

    // A new update replaces the dialog together with its closing state.
    key(update) {
        TvConfirmDialog(
            title = update.title,
            description = update.changelog,
            primaryText = stringResource(R.string.update),
            secondaryText = stringResource(if (update.canSkip) R.string.skip_update else R.string.cancel),
            onPrimary = {
                val activity = context.getActivity()
                if (activity != null) TvAppUpdates.install(activity, update) else TvAppUpdates.dismiss()
            },
            onSecondary = {
                if (update.canSkip) TvAppUpdates.skip(context, update) else TvAppUpdates.dismiss()
            },
            onDismiss = TvAppUpdates::dismiss,
        )
    }
}
