package app.bacalah.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import app.bacalah.navigation.DetailsRoute
import app.bacalah.navigation.HomeRoute
import app.bacalah.navigation.LibraryRoute
import app.bacalah.navigation.ReaderRoute
import app.bacalah.navigation.SearchRoute
import app.bacalah.navigation.SettingsRoute
import app.bacalah.ui.components.SectionHeading
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.Motion

val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope> {
    error("SharedTransitionLayout missing")
}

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

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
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
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BacalahColors.Ink950),
                ) {
                    composable<HomeRoute> {
                        HomeScreenPlaceholder(
                            animatedVisibilityScope = this,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                    composable<LibraryRoute> {
                        LibraryScreenPlaceholder(
                            animatedVisibilityScope = this,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                    composable<SearchRoute> {
                        SearchScreenPlaceholder(
                            animatedVisibilityScope = this,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                    composable<SettingsRoute> {
                        SettingsScreenPlaceholder(
                            animatedVisibilityScope = this,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                    composable<DetailsRoute> { entry ->
                        DetailsScreenPlaceholder(
                            route = entry.toRoute<DetailsRoute>(),
                            animatedVisibilityScope = this,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                    composable<ReaderRoute> { entry ->
                        ReaderScreenPlaceholder(
                            route = entry.toRoute<ReaderRoute>(),
                            animatedVisibilityScope = this,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                }
            }
        }
    }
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
    NavigationBar(
        containerColor = BacalahColors.Ink900,
        contentColor = BacalahColors.TextPrimary,
        tonalElevation = 0.dp,
        modifier = Modifier.drawBehind {
            drawLine(
                color = BacalahColors.Hairline,
                start = Offset.Zero,
                end = Offset(size.width, 0f),
                strokeWidth = 1.dp.toPx(),
            )
        },
    ) {
        TopLevelTabs.forEach { tab ->
            val selected = tab.matches(currentDestination)
            val iconScale = remember { Animatable(1f) }
            LaunchedEffect(selected) {
                if (selected) {
                    iconScale.animateTo(1.12f, Motion.PressSpring)
                    iconScale.animateTo(1f, Motion.PressSpring)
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
                    Text(text = tab.label, style = MaterialTheme.typography.labelLarge)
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

// Placeholder screens: Tasks 10-15 replace these bodies (or swap the call sites in BacalahApp) with
// the real screens. Each receives its AnimatedVisibilityScope for shared-element transitions.

@Composable
fun HomeScreenPlaceholder(
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) = ScreenPlaceholder("Home", "Home placeholder", modifier)

@Composable
fun LibraryScreenPlaceholder(
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) = ScreenPlaceholder("Library", "Library placeholder", modifier)

@Composable
fun SearchScreenPlaceholder(
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) = ScreenPlaceholder("Search", "Search placeholder", modifier)

@Composable
fun SettingsScreenPlaceholder(
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) = ScreenPlaceholder("Settings", "Settings placeholder", modifier)

@Composable
fun DetailsScreenPlaceholder(
    route: DetailsRoute,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) = ScreenPlaceholder("Details", "Manga ${route.mangaId}", modifier)

@Composable
fun ReaderScreenPlaceholder(
    route: ReaderRoute,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) = ScreenPlaceholder("Reader", "Chapter ${route.chapterId}", modifier)

@Composable
private fun ScreenPlaceholder(
    heading: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeading(text = heading)
        Text(text = body, style = MaterialTheme.typography.bodyMedium, color = BacalahColors.TextSecondary)
    }
}
