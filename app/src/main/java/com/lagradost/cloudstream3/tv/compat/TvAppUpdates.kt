package com.lagradost.cloudstream3.tv.compat

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.services.PackageInstallerService
import com.lagradost.cloudstream3.utils.ApkInstaller
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.InAppUpdater.downloadUpdate
import com.lagradost.cloudstream3.utils.InAppUpdater.getAppUpdate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bridge to the legacy [com.lagradost.cloudstream3.utils.InAppUpdater] for the TV UI: checks GitHub and
 * hands the found update to `TvApp`, which shows it in a TV dialog (instead of the AppCompat AlertDialog
 * of `runAutoUpdate`). Same rules as `runAutoUpdate`: the automatic check respects the auto-update
 * setting and a skipped version, the check from Settings does not.
 */
object TvAppUpdates {
    data class PendingUpdate(
        val title: String,
        val changelog: String?,
        val url: String,
        val nodeId: String?,
        /** Only the automatic check offers "Skip this update". */
        val canSkip: Boolean,
    )

    private val _pending = MutableStateFlow<PendingUpdate?>(null)
    val pending: StateFlow<PendingUpdate?> = _pending.asStateFlow()

    private val markdownLinkRegex = Regex("\\[(.*?)]\\((.*?)\\)")

    /** Blocking network call, run off the main thread. Returns false when there is no update to show. */
    suspend fun check(activity: Activity, fromUser: Boolean): Boolean {
        val settings = PreferenceManager.getDefaultSharedPreferences(activity)
        if (!fromUser && !settings.getBoolean(activity.getString(R.string.auto_update_key), true)) {
            return false
        }

        val update = activity.getAppUpdate(installPrerelease = false)
        val url = update.updateURL
        if (!update.shouldUpdate || url == null) return false

        val skippedNodeId = settings.getString(activity.getString(R.string.skip_update_key), "")
        if (!fromUser && update.updateNodeId == skippedNodeId) return false

        _pending.value = PendingUpdate(
            title = activity.getString(
                R.string.new_update_format,
                BuildConfig.VERSION_NAME,
                update.updateVersion
            ),
            // Markdown links look cluttered as plain text: keep only their labels.
            changelog = update.changelog?.replace(markdownLinkRegex) { it.groupValues[1] },
            url = url,
            nodeId = update.updateNodeId,
            canSkip = !fromUser,
        )
        return true
    }

    fun install(activity: Activity, update: PendingUpdate) {
        _pending.value = null
        // Forcefully start any delayed installations
        if (ApkInstaller.delayedInstaller?.startInstallation() == true) return

        showToast(R.string.download_started, Toast.LENGTH_LONG)
        // Same default as Settings > Updates > APK installer in the TV UI.
        val installer = PreferenceManager.getDefaultSharedPreferences(activity)
            .getInt(activity.getString(R.string.apk_installer_key), 0)
        if (installer == 0) {
            ContextCompat.startForegroundService(
                activity,
                PackageInstallerService.getIntent(activity, update.url)
            )
        } else {
            ioSafe {
                if (!activity.downloadUpdate(update.url)) {
                    showToast(R.string.download_failed, Toast.LENGTH_LONG)
                }
            }
        }
    }

    fun skip(context: Context, update: PendingUpdate) {
        _pending.value = null
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putString(context.getString(R.string.skip_update_key), update.nodeId ?: "")
        }
    }

    fun dismiss() {
        _pending.value = null
    }
}
