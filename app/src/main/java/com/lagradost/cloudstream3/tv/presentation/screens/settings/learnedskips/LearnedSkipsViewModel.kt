package com.lagradost.cloudstream3.tv.presentation.screens.settings.learnedskips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.tv.presentation.screens.player.skip.PlayerShowStatsStore
import com.lagradost.cloudstream3.tv.presentation.screens.player.skip.ShowPlaybackStats
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class LearnedSkipRow(
    val parentId: Int,
    /** Null when the name is not stored anywhere. */
    val title: String?,
    val introLengthMs: Long?,
    /** Skips recorded, but not yet two similar ones. */
    val introPending: Boolean,
    val creditsLeadMs: Long?,
)

internal class LearnedSkipsViewModel : ViewModel() {
    private val _rows = MutableStateFlow<List<LearnedSkipRow>?>(null)

    /** Null while loading. */
    val rows = _rows.asStateFlow()

    fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            _rows.value = PlayerShowStatsStore.all()
                .map { (parentId, stats) -> stats.toRow(parentId) }
                .sortedBy { it.title?.lowercase() }
        }
    }

    fun remove(parentId: Int) {
        PlayerShowStatsStore.remove(parentId)
        _rows.update { rows -> rows?.filterNot { it.parentId == parentId } }
    }

    private fun ShowPlaybackStats.toRow(parentId: Int): LearnedSkipRow {
        val intro = learnedIntro()
        return LearnedSkipRow(
            parentId = parentId,
            title = title ?: storedName(parentId),
            introLengthMs = intro?.lengthMs,
            introPending = intro == null && introSkips.isNotEmpty(),
            creditsLeadMs = learnedCreditsLeadMs(),
        )
    }

    /** Entries learned before the title was stored with them. */
    private fun storedName(parentId: Int): String? = runCatching {
        getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, parentId.toString())?.name
            ?: DataStoreHelper.getBookmarkedData(parentId)?.name
            ?: DataStoreHelper.getFavoritesData(parentId)?.name
            ?: DataStoreHelper.getSubscribedData(parentId)?.name
    }.getOrNull()
}
