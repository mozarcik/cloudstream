package com.lagradost.cloudstream3.tv.presentation.screens.dashboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.lagradost.cloudstream3.tv.compat.home.MediaItemCompat
import com.lagradost.cloudstream3.tv.presentation.screens.Screens
import com.lagradost.cloudstream3.tv.presentation.theme.TvDimens
import com.lagradost.cloudstream3.tv.presentation.screens.downloads.DownloadMediaType
import com.lagradost.cloudstream3.tv.presentation.screens.downloads.DownloadsScreen
import com.lagradost.cloudstream3.tv.presentation.screens.home.HomeFeedGridScreen
import com.lagradost.cloudstream3.tv.presentation.screens.home.HomeFeedGridSelectionStore
import com.lagradost.cloudstream3.tv.presentation.screens.home.HomeScreenV2
import com.lagradost.cloudstream3.tv.presentation.screens.library.LibraryFeedGridScreen
import com.lagradost.cloudstream3.tv.presentation.screens.library.LibraryFeedGridSelectionStore
import com.lagradost.cloudstream3.tv.presentation.screens.library.LibraryListsScreen
import com.lagradost.cloudstream3.tv.presentation.screens.player.PlayerStartTarget
import com.lagradost.cloudstream3.tv.presentation.screens.profile.ProfileScreen
import com.lagradost.cloudstream3.tv.presentation.screens.search.SearchFeedGridScreen
import com.lagradost.cloudstream3.tv.presentation.screens.search.SearchFeedGridSelectionStore
import com.lagradost.cloudstream3.tv.presentation.screens.search.SearchScreen
import com.lagradost.cloudstream3.tv.presentation.screens.settings.masterdetail.MasterDetailSettingsScreen
import com.lagradost.cloudstream3.tv.presentation.utils.Padding

val ParentPadding = PaddingValues(vertical = 16.dp, horizontal = 58.dp)
/** Space above screens that do not draw their own backdrop (what the old top bar used to take). */
internal val DashboardContentTopInset = 56.dp

@Composable
fun rememberChildPadding(direction: LayoutDirection = LocalLayoutDirection.current): Padding {
    return remember {
        Padding(
            start = ParentPadding.calculateStartPadding(direction) + 8.dp,
            top = ParentPadding.calculateTopPadding(),
            end = ParentPadding.calculateEndPadding(direction) + 8.dp,
            bottom = ParentPadding.calculateBottomPadding()
        )
    }
}

@Composable
internal fun DashboardScreen(
    openCategoryMovieList: (categoryId: String) -> Unit,
    openMovieDetailsScreen: (movie: MediaItemCompat.Movie) -> Unit,
    openTvSeriesDetailsScreen: (series: MediaItemCompat.TvSeries) -> Unit,
    openMediaDetailsScreen: (media: MediaItemCompat.Other) -> Unit,
    openTmdbLibraryDetailsScreen: (item: MediaItemCompat) -> Boolean,
    openVideoPlayer: (url: String, apiName: String, playbackTarget: PlayerStartTarget) -> Unit,
    isComingBackFromDifferentScreen: Boolean,
    resetIsComingBackFromDifferentScreen: () -> Unit,
    searchPrefillQuery: String?,
    onSearchPrefillConsumed: () -> Unit,
    onBackPressed: () -> Unit
) {
    val navController = rememberNavController()

    DashboardScaffold(
        isComingBackFromDifferentScreen = isComingBackFromDifferentScreen,
        resetIsComingBackFromDifferentScreen = resetIsComingBackFromDifferentScreen,
        searchPrefillQuery = searchPrefillQuery,
        onSearchPrefillConsumed = onSearchPrefillConsumed,
        onBackPressed = onBackPressed,
        navController = navController,
    ) { controller, bodyModifier, bodyContext ->
        Body(
            openMovieDetailsScreen = openMovieDetailsScreen,
            openTvSeriesDetailsScreen = openTvSeriesDetailsScreen,
            openMediaDetailsScreen = openMediaDetailsScreen,
            openTmdbLibraryDetailsScreen = openTmdbLibraryDetailsScreen,
            openVideoPlayer = openVideoPlayer,
            homeContentRefreshToken = bodyContext.homeContentRefreshToken,
            goHomeAndEnterContent = bodyContext.goHomeAndEnterContent,
            libraryMenu = bodyContext.libraryMenu,
            openLibraryListGrid = bodyContext.openLibraryListGrid,
            navController = controller,
            modifier = bodyModifier,
        )
    }
}

@Composable
private fun Body(
    openMovieDetailsScreen: (movie: MediaItemCompat.Movie) -> Unit,
    openTvSeriesDetailsScreen: (series: MediaItemCompat.TvSeries) -> Unit,
    openMediaDetailsScreen: (media: MediaItemCompat.Other) -> Unit,
    openTmdbLibraryDetailsScreen: (item: MediaItemCompat) -> Boolean,
    openVideoPlayer: (url: String, apiName: String, playbackTarget: PlayerStartTarget) -> Unit,
    homeContentRefreshToken: Int,
    goHomeAndEnterContent: () -> Unit,
    libraryMenu: TvLibraryMenuViewModel,
    openLibraryListGrid: (providerName: String, listKey: String) -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        modifier = modifier,
        navController = navController,
        startDestination = Screens.Home(),
        enterTransition = { dashboardEnterTransition() },
        exitTransition = { dashboardExitTransition() },
        popEnterTransition = { dashboardEnterTransition() },
        popExitTransition = { dashboardExitTransition() },
    ) {
        dashboardComposable(Screens.Profile()) {
            ProfileScreen(
                modifier = Modifier.fillMaxSize(),
            )
        }
        dashboardComposable(Screens.Sources()) {
             PlaceholderScreen("Sources - Coming Soon")
        }
        dashboardComposable(Screens.Home()) {
            key(homeContentRefreshToken) {
                HomeScreenV2(
                    onMediaClick = { item ->
                        when (item) {
                            is MediaItemCompat.Movie -> {
                                openMovieDetailsScreen(item)
                            }
                            is MediaItemCompat.TvSeries -> {
                                openTvSeriesDetailsScreen(item)
                            }
                            is MediaItemCompat.Other -> {
                                openMediaDetailsScreen(item)
                            }
                        }
                    },
                    onContinueWatchingPlay = { item ->
                        val playbackTarget = item.continueWatching?.let { continueWatching ->
                            val episodeId = continueWatching.episodeId
                                ?: return@let PlayerStartTarget.Default
                            if (continueWatching.isFromDownload) {
                                PlayerStartTarget.DownloadedEpisode(episodeId)
                            } else {
                                PlayerStartTarget.ResumeEpisode(episodeId)
                            }
                        } ?: PlayerStartTarget.Default
                        openVideoPlayer(item.url, item.apiName, playbackTarget)
                    },
                    onOpenFeedGrid = { feed ->
                        HomeFeedGridSelectionStore.setSelectedFeed(feed)
                        navController.navigate(Screens.HomeFeedGrid())
                    },
                )
            }
        }
        dashboardComposable(Screens.HomeFeedGrid()) {
            HomeFeedGridScreen(
                onMediaClick = { item ->
                    when (item) {
                        is MediaItemCompat.Movie -> {
                            openMovieDetailsScreen(item)
                        }

                        is MediaItemCompat.TvSeries -> {
                            openTvSeriesDetailsScreen(item)
                        }

                        is MediaItemCompat.Other -> {
                            openMediaDetailsScreen(item)
                        }
                    }
                },
                onBack = {
                    navController.popBackStack()
                },
            )
        }
        dashboardComposable(Screens.Library()) {
            val state by libraryMenu.listsUiState.collectAsStateWithLifecycle()
            LibraryListsScreen(
                state = state,
                lastFocusedKey = { libraryMenu.openedListKey ?: libraryMenu.lastFocusedListKey },
                onFocusedKey = { key ->
                    libraryMenu.lastFocusedListKey = key
                    if (libraryMenu.openedListKey == key) libraryMenu.openedListKey = null
                },
                onOpenList = { providerName, listKey ->
                    libraryMenu.openedListKey = listKey
                    openLibraryListGrid(providerName, listKey)
                },
                onTogglePin = libraryMenu::togglePin,
            )
        }
        dashboardComposable(Screens.LibraryFeedGrid()) {
            val providers by libraryMenu.providers.collectAsStateWithLifecycle()
            val providerName = LibraryFeedGridSelectionStore.accountName
            val listKey = LibraryFeedGridSelectionStore.listKey
            // After a reload (the refresh button, or a library change elsewhere) the grid shows the new contents.
            LaunchedEffect(providers, listKey) {
                val key = listKey ?: return@LaunchedEffect
                libraryMenu.section(key)?.let { LibraryFeedGridSelectionStore.setSelectedSection(it, key) }
            }
            LibraryFeedGridScreen(
                onRefresh = providerName?.takeIf { listKey != null }?.let { name -> { libraryMenu.refreshProvider(name) } },
                isRefreshing = providers.firstOrNull { it.providerName == providerName }?.isLoading == true,
                onMediaClick = { item ->
                    if (openTmdbLibraryDetailsScreen(item)) {
                        return@LibraryFeedGridScreen
                    }
                    when (item) {
                        is MediaItemCompat.Movie -> {
                            openMovieDetailsScreen(item)
                        }
                        is MediaItemCompat.TvSeries -> {
                            openTvSeriesDetailsScreen(item)
                        }
                        is MediaItemCompat.Other -> {
                            openMediaDetailsScreen(item)
                        }
                    }
                },
                onBack = {
                    navController.popBackStack()
                },
            )
        }
        dashboardComposable(Screens.Downloads()) {
            DownloadsScreen(
                onOpenDetails = { item ->
                    if (item.sourceUrl.isNotBlank() && item.apiName.isNotBlank()) {
                        when (item.mediaType) {
                            DownloadMediaType.Movie -> {
                                openMovieDetailsScreen(
                                    MediaItemCompat.Movie(
                                        id = item.id,
                                        url = item.sourceUrl,
                                        apiName = item.apiName,
                                        name = item.title,
                                        posterUri = item.posterUrl.orEmpty(),
                                        type = null,
                                        score = null,
                                        backdropUri = item.backdropUrl,
                                        description = item.description
                                    )
                                )
                            }

                            DownloadMediaType.Series -> {
                                openTvSeriesDetailsScreen(
                                    MediaItemCompat.TvSeries(
                                        id = item.id,
                                        url = item.sourceUrl,
                                        apiName = item.apiName,
                                        name = item.title,
                                        posterUri = item.posterUrl.orEmpty(),
                                        type = null,
                                        score = null,
                                        backdropUri = item.backdropUrl,
                                        description = item.description
                                    )
                                )
                            }

                            DownloadMediaType.Media -> {
                                openMediaDetailsScreen(
                                    MediaItemCompat.Other(
                                        id = item.id,
                                        url = item.sourceUrl,
                                        apiName = item.apiName,
                                        name = item.title,
                                        posterUri = item.posterUrl.orEmpty(),
                                        type = null,
                                        score = null,
                                        backdropUri = item.backdropUrl,
                                        description = item.description
                                    )
                                )
                            }
                        }
                    }
                },
                onPlayDownloaded = { item ->
                    openVideoPlayer(
                        item.sourceUrl.ifBlank { "download://local" },
                        item.apiName.ifBlank { "download" },
                        item.serverItemId?.let(PlayerStartTarget::ServerItem)
                            ?: PlayerStartTarget.DownloadedEpisode(item.episodeId)
                    )
                },
            )
        }
        dashboardComposable(Screens.Search()) {
            SearchScreen(
                onMediaClick = { item ->
                    when (item) {
                        is MediaItemCompat.Movie -> {
                            openMovieDetailsScreen(item)
                        }
                        is MediaItemCompat.TvSeries -> {
                            openTvSeriesDetailsScreen(item)
                        }
                        is MediaItemCompat.Other -> {
                            openMediaDetailsScreen(item)
                        }
                    }
                },
                onOpenFeedGrid = { section ->
                    SearchFeedGridSelectionStore.setSelectedSection(section)
                    navController.navigate(Screens.SearchFeedGrid())
                },
            )
        }
        dashboardComposable(Screens.SearchFeedGrid()) {
            SearchFeedGridScreen(
                onMediaClick = { item ->
                    when (item) {
                        is MediaItemCompat.Movie -> {
                            openMovieDetailsScreen(item)
                        }
                        is MediaItemCompat.TvSeries -> {
                            openTvSeriesDetailsScreen(item)
                        }
                        is MediaItemCompat.Other -> {
                            openMediaDetailsScreen(item)
                        }
                    }
                },
                onBack = {
                    navController.popBackStack()
                },
            )
        }
        dashboardComposable(Screens.Settings()) {
            DashboardSettingsRouteScreen(onExitSettings = goHomeAndEnterContent)
        }
    }
}

@Composable
fun DashboardSettingsRouteScreen(
    onExitSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            // The panels start after the nav rail, like the content of every other screen.
            .padding(start = TvDimens.RailWidth)
    ) {
        MasterDetailSettingsScreen(
            onExitSettings = onExitSettings,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun PlaceholderScreen(name: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "$name - Coming Soon",
            style = MaterialTheme.typography.headlineMedium
        )
    }
}
