package app.bacalah.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.bacalah.core.AppContainer
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.feature.details.DetailsScreen
import app.bacalah.feature.home.HomeScreen
import app.bacalah.feature.library.LibraryScreen
import app.bacalah.feature.reader.ReaderScreen
import app.bacalah.feature.search.SearchScreen
import app.bacalah.feature.settings.SettingsScreen
import app.bacalah.navigation.DetailsRoute
import app.bacalah.navigation.HomeRoute
import app.bacalah.navigation.LibraryRoute
import app.bacalah.navigation.ReaderRoute
import app.bacalah.navigation.SearchRoute
import app.bacalah.navigation.SettingsRoute
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.LocalReducedMotion
import app.bacalah.ui.theme.Motion
import app.bacalah.ui.theme.rememberReducedMotion

val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope> {
    error("SharedTransitionLayout missing")
}

/**
 * Shared-element key of the last tapped cover. Trending and Latest set their distinct cover keys before
 * navigating to Details, which reads the same key for its header cover so the morph matches the tapped cover.
 */
val LocalCoverTransitionKey = compositionLocalOf<MutableState<String>> { mutableStateOf("cover") }

private data class TopLevelTab(
    val label: String,
    val icon: ImageVector,
    val route: Any,
    val matches: (NavDestination?) -> Boolean,
)

private val TopLevelTabs = listOf(
    TopLevelTab("Home", Icons.Rounded.Home, HomeRoute) { it?.hasRoute<HomeRoute>() == true },
    TopLevelTab("Library", Icons.Rounded.AutoStories, LibraryRoute()) { it?.hasRoute<LibraryRoute>() == true },
    TopLevelTab("Search", Icons.Rounded.Search, SearchRoute) { it?.hasRoute<SearchRoute>() == true },
    TopLevelTab("Settings", Icons.Rounded.Settings, SettingsRoute) { it?.hasRoute<SettingsRoute>() == true },
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun BacalahApp(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val reducedMotion = rememberReducedMotion()
    val coverTransitionKey = remember { mutableStateOf("cover") }
    val density = LocalDensity.current
    val riseOffsetPx = with(density) { 12.dp.roundToPx() }

    // Single owner of the Activity window's keep-screen-on flag: on for manga screens (Details, Reader), off elsewhere.
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    LaunchedEffect(currentDestination, activity) {
        val keepAwake = currentDestination?.hasRoute<DetailsRoute>() == true ||
            currentDestination?.hasRoute<ReaderRoute>() == true
        activity?.window?.let { w ->
            if (keepAwake) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    DisposableEffect(activity) {
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val tabEnter: () -> EnterTransition = {
        fadeIn(animationSpec = Motion.EffectsTween) +
            if (reducedMotion) {
                EnterTransition.None
            } else {
                slideInVertically(animationSpec = Motion.EffectsOffsetTween) { riseOffsetPx }
            }
    }
    val tabExit: () -> ExitTransition = {
        fadeOut(animationSpec = Motion.EffectsTween)
    }
    val detailsPushEnter: () -> EnterTransition = { fadeIn(animationSpec = Motion.EffectsTween) }
    val detailsPushExit: () -> ExitTransition = { fadeOut(animationSpec = Motion.EffectsTween) }

    SharedTransitionLayout {
        CompositionLocalProvider(
            LocalSharedTransitionScope provides this,
            LocalReducedMotion provides reducedMotion,
            LocalCoverTransitionKey provides coverTransitionKey,
        ) {
            Scaffold(
                containerColor = BacalahColors.Ink950,
                contentColor = BacalahColors.TextPrimary,
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (currentDestination?.hasRoute<ReaderRoute>() != true) {
                        BacalahBottomBar(
                            navController = navController,
                            currentDestination = currentDestination,
                        )
                    }
                },
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    enterTransition = {
                        if (initialState.destination.hasRoute<DetailsRoute>() ||
                            targetState.destination.hasRoute<DetailsRoute>()
                        ) {
                            detailsPushEnter()
                        } else {
                            tabEnter()
                        }
                    },
                    exitTransition = {
                        if (initialState.destination.hasRoute<DetailsRoute>() ||
                            targetState.destination.hasRoute<DetailsRoute>()
                        ) {
                            detailsPushExit()
                        } else {
                            tabExit()
                        }
                    },
                    popEnterTransition = {
                        if (initialState.destination.hasRoute<DetailsRoute>() ||
                            targetState.destination.hasRoute<DetailsRoute>()
                        ) {
                            detailsPushEnter()
                        } else {
                            tabEnter()
                        }
                    },
                    popExitTransition = {
                        if (initialState.destination.hasRoute<DetailsRoute>() ||
                            targetState.destination.hasRoute<DetailsRoute>()
                        ) {
                            detailsPushExit()
                        } else {
                            tabExit()
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BacalahColors.Ink950),
                ) {
                    composable<HomeRoute> {
                        val homeAnimatedVisibilityScope = this
                        Box(modifier = Modifier.padding(innerPadding)) {
                            HomeScreen(
                                container = container,
                                animatedVisibilityScope = homeAnimatedVisibilityScope,
                                onOpenManga = { mangaId ->
                                    navController.navigate(DetailsRoute(mangaId.value))
                                },
                                onOpenReader = { mangaId, chapterId, page ->
                                    navController.navigate(ReaderRoute(mangaId.value, chapterId.value, page))
                                },
                                onSearchClick = {
                                    navController.navigate(SearchRoute) {
                                        popUpTo(HomeRoute) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                            )
                        }
                    }
                    composable<LibraryRoute> { entry ->
                        val route = entry.toRoute<LibraryRoute>()
                        val libraryAnimatedVisibilityScope = this
                        Box(modifier = Modifier.padding(innerPadding)) {
                            LibraryScreen(
                                container = container,
                                animatedVisibilityScope = libraryAnimatedVisibilityScope,
                                initialShowDownloads = route.showDownloads,
                                onOpenManga = { mangaId ->
                                    navController.navigate(DetailsRoute(mangaId.value))
                                },
                                onOpenReader = { mangaId, chapterId, page ->
                                    navController.navigate(ReaderRoute(mangaId.value, chapterId.value, page))
                                },
                                onSearchClick = {
                                    navController.navigate(SearchRoute) {
                                        popUpTo(HomeRoute) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                            )
                        }
                    }
                    composable<SearchRoute> {
                        val searchAnimatedVisibilityScope = this
                        Box(modifier = Modifier.padding(innerPadding)) {
                            SearchScreen(
                                container = container,
                                animatedVisibilityScope = searchAnimatedVisibilityScope,
                                onOpenManga = { mangaId ->
                                    navController.navigate(DetailsRoute(mangaId.value))
                                },
                            )
                        }
                    }
                    composable<SettingsRoute> {
                        Box(modifier = Modifier.padding(innerPadding)) {
                            SettingsScreen(
                                container = container,
                                onOpenDownloads = {
                                    // Avoid restoreState so a previously saved Library grid state cannot
                                    // override LibraryRoute(showDownloads = true).
                                    navController.navigate(LibraryRoute(showDownloads = true)) {
                                        popUpTo(HomeRoute) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = false
                                    }
                                },
                            )
                        }
                    }
                    composable<DetailsRoute> { entry ->
                        val route = entry.toRoute<DetailsRoute>()
                        val detailsAnimatedVisibilityScope = this
                        Box(modifier = Modifier.padding(innerPadding)) {
                            DetailsScreen(
                                container = container,
                                mangaId = MangaId(route.mangaId),
                                animatedVisibilityScope = detailsAnimatedVisibilityScope,
                                onBack = { navController.popBackStack() },
                                onOpenReader = { mid, cid, page ->
                                    navController.navigate(ReaderRoute(mid.value, cid.value, page))
                                },
                            )
                        }
                    }
                    composable<ReaderRoute> { entry ->
                        val route = entry.toRoute<ReaderRoute>()
                        ReaderScreen(
                            container = container,
                            mangaId = MangaId(route.mangaId),
                            chapterId = ChapterId(route.chapterId),
                            initialPage = route.page,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

private fun navigateToTab(navController: NavHostController, tab: TopLevelTab) {
    navController.navigate(tab.route) {
        popUpTo(HomeRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun BacalahBottomBar(
    navController: NavHostController,
    currentDestination: NavDestination?,
) {
    val reducedMotion = LocalReducedMotion.current
    Column {
        HorizontalDivider(color = BacalahColors.Hairline, thickness = 1.dp)
        NavigationBar(
            containerColor = BacalahColors.Ink900,
            contentColor = BacalahColors.TextPrimary,
            tonalElevation = 0.dp,
        ) {
            TopLevelTabs.forEach { tab ->
                val selected = tab.matches(currentDestination)
                val iconScale = remember { Animatable(1f) }
                LaunchedEffect(selected, reducedMotion) {
                    if (selected && !reducedMotion) {
                        iconScale.animateTo(1.12f, Motion.SpatialSpring)
                        iconScale.animateTo(1f, Motion.SpatialSpring)
                    } else if (!selected) {
                        iconScale.snapTo(1f)
                    }
                }
                NavigationBarItem(
                    selected = selected,
                    onClick = { navigateToTab(navController, tab) },
                    icon = {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            modifier = Modifier.graphicsLayer {
                                scaleX = iconScale.value
                                scaleY = iconScale.value
                            },
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BacalahColors.Ember,
                        selectedTextColor = BacalahColors.Ember,
                        indicatorColor = BacalahColors.Ink800,
                        unselectedIconColor = BacalahColors.TextSecondary,
                        unselectedTextColor = BacalahColors.TextSecondary,
                    ),
                )
            }
        }
    }
}
