package com.materialvpn.ui.navigation

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.materialvpn.di.AppGraph

/**
 * Application shell. Compact widths use a bottom `NavigationBar`; medium and
 * expanded widths use a `NavigationRail`. Modal destinations hide the
 * navigation surface entirely. Navigation Compose owns the back stack, and the
 * cold-start destination is always Home.
 */
@Composable
fun MaterialVpnApp(
    appGraph: AppGraph,
    windowSizeClass: WindowSizeClass,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val pendingDeepLink by appGraph.container.deepLinkState.pending
        .collectAsStateWithLifecycle()

    // A subscription page (or any app) can offer `materialvpn://add-sub` links;
    // consume the newest one and open Add Config with the URL prefilled.
    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        appGraph.container.deepLinkState.consume()
        navController.navigate(ModalDestination.ADD_CONFIG.route) { launchSingleTop = true }
        navController
            .getBackStackEntry(ModalDestination.ADD_CONFIG.route)
            .savedStateHandle[DEEP_LINK_KEY] = link.url
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isModal = ModalDestination.entries.any { it.route == currentRoute }
    val useRail = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!isModal && !useRail) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = { navController.navigateToTopLevel(destination) },
                            icon = { Icon(imageVector = destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { contentPadding ->
        if (useRail && !isModal) {
            Row(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
            ) {
                NavigationRail(windowInsets = WindowInsets.systemBars) {
                    TopLevelDestination.entries.forEach { destination ->
                        NavigationRailItem(
                            selected = currentRoute == destination.route,
                            onClick = { navController.navigateToTopLevel(destination) },
                            icon = { Icon(imageVector = destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
                MaterialVpnNavHost(
                    navController = navController,
                    appGraph = appGraph,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            MaterialVpnNavHost(
                navController = navController,
                appGraph = appGraph,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
            )
        }
    }
}
