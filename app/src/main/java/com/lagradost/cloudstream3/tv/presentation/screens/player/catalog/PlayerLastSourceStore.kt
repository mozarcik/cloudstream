package com.lagradost.cloudstream3.tv.presentation.screens.player.catalog

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount

private const val LastSourceFolder = "tv_player_last_source"

/**
 * Source that last played for a show (or movie), keyed by its parent id. Seeds
 * [PlayerCatalogStore.preferredLink] when the player opens, so the next episode starts on the
 * mirror that worked last time instead of the top of the list.
 */
internal object PlayerLastSourceStore {
    private val folder get() = "$currentAccount/$LastSourceFolder"

    fun get(parentId: Int): PreferredLink? =
        runCatching { getKey<PreferredLink>(folder, parentId.toString()) }.getOrNull()

    fun set(parentId: Int, link: PreferredLink) {
        if (get(parentId) == link) return
        setKey(folder, parentId.toString(), link)
    }
}
