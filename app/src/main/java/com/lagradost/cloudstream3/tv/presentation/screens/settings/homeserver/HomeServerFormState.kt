package com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.lagradost.cloudstream3.homeserver.HomeServerApi
import com.lagradost.cloudstream3.homeserver.HomeServerConfig
import com.lagradost.cloudstream3.homeserver.HomeServerSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Values and actions of the home server form, shared by the TV and the phone view. Every change is saved at once. */
@Stable
class HomeServerFormState(private val context: Context, private val scope: CoroutineScope) {
    var url by mutableStateOf(HomeServerConfig.baseUrl(context).orEmpty())
        private set
    var sync by mutableStateOf(HomeServerConfig.syncSwitch(context))
        private set
    var autoUpload by mutableStateOf(HomeServerConfig.autoUpload(context))
        private set
    var deleteAfter by mutableStateOf(HomeServerConfig.deleteAfterUpload(context))
        private set
    var testing by mutableStateOf(false)
        private set

    /** Null until the connection was tested with the current address. */
    var testResult by mutableStateOf<Boolean?>(null)
        private set

    val canTest: Boolean get() = url.isNotBlank() && !testing

    fun changeUrl(value: String) {
        url = value
        HomeServerConfig.setBaseUrl(context, value)
        testResult = null
    }

    fun test() {
        testing = true
        scope.launch {
            testResult = HomeServerApi(HomeServerConfig.baseUrl(context) ?: "").health()
            testing = false
            // First contact with a server: fetch (or, if it is empty, provide) the shared backup right away.
            if (testResult == true) HomeServerSync.syncOnOpen(context, force = true)
        }
    }

    fun toggleSync() {
        sync = !sync
        HomeServerConfig.setSync(context, sync)
        if (sync) HomeServerSync.syncOnOpen(context, force = true)
    }

    fun toggleAutoUpload() {
        autoUpload = !autoUpload
        HomeServerConfig.setAutoUpload(context, autoUpload)
    }

    fun toggleDeleteAfter() {
        deleteAfter = !deleteAfter
        HomeServerConfig.setDeleteAfterUpload(context, deleteAfter)
    }
}

@Composable
fun rememberHomeServerFormState(): HomeServerFormState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) { HomeServerFormState(context, scope) }
}
