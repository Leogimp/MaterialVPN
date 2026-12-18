package com.materialvpn.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.materialvpn.di.AppGraph
import com.materialvpn.feature.addconfig.AddConfigEffect
import com.materialvpn.feature.addconfig.AddConfigScreen
import com.materialvpn.feature.addconfig.AddConfigViewModel
import com.materialvpn.feature.configs.ConfigsRoute
import com.materialvpn.feature.home.HomeRoute
import com.materialvpn.feature.plans.PlansRoute
import com.materialvpn.feature.plans.SubscriptionDetailsEffect
import com.materialvpn.feature.plans.SubscriptionDetailsScreen
import com.materialvpn.feature.plans.SubscriptionDetailsViewModel
import com.materialvpn.feature.qr.QrScannerRoute
import com.materialvpn.feature.settings.SettingsRoute

/** Saved-state key used to hand a scanned QR value back to Add Config. */
private const val QR_RESULT_KEY = "qr_scanner_result"

private const val EMPTY_QR_RESULT = ""

/** Saved-state key used to hand a `materialvpn://add-sub` link to Add Config. */
private const val DEEP_LINK_KEY = "deep_link_sub_url"

private const val EMPTY_DEEP_LINK = ""

/**
 * Hosts every destination: the four top-level screens and the two modal
 * full-screen routes. Top-level entries preserve their own state; modals hide
 * the adaptive navigation and handle the system-bar insets themselves.
 */
@Composable
fun MaterialVpnNavHost(
    navController: NavHostController,
    appGraph: AppGraph,
    modifier: Modifier = Modifier,
) {
    // A subscription page (or any app) can offer `materialvpn://add-sub` links;
    // consume the newest one and open Add Config with the URL prefilled.
    val pendingDeepLink by
        appGraph.container.deepLinkState.pending
            .collectAsStateWithLifecycle()
    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        appGraph.container.deepLinkState.consume()
        navController.navigate(ModalDestination.ADD_CONFIG.route) { launchSingleTop = true }
        navController
            .getBackStackEntry(ModalDestination.ADD_CONFIG.route)
            .savedStateHandle[DEEP_LINK_KEY] = link.url
    }

    NavHost(
        navController = navController,
        startDestination = TopLevelDestination.HOME.route,
        modifier = modifier,
        // Navigation Compose defaults to a 700ms cross-fade; switch pages
        // instantly instead. These NavHost-level defaults apply to every
        // destination (top-level and modal) for both push and pop.
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
        sizeTransform = null,
    ) {
        composable(TopLevelDestination.HOME.route) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
            ) {
                HomeRoute(
                    viewModel = viewModel(factory = appGraph.homeViewModelFactory),
                    onOpenConfigs = { navController.navigateToTopLevel(TopLevelDestination.CONFIGS) },
                )
            }
        }
        composable(TopLevelDestination.CONFIGS.route) {
            ConfigsRoute(
                viewModel = viewModel(factory = appGraph.configsViewModelFactory),
                onAddConfig = { navController.navigate(ModalDestination.ADD_CONFIG.route) },
                // The per-profile Connect action starts the tunnel through the
                // shared ConfigsViewModel and jumps to Home, which reflects the
                // connecting/connected/error states. Saved-state navigation
                // keeps the Configs tab (and its in-flight work) alive.
                onConnectToProfile = { navController.navigateToTopLevel(TopLevelDestination.HOME) },
            )
        }
        composable(TopLevelDestination.PLANS.route) {
            PlansRoute(
                viewModel = viewModel(factory = appGraph.plansViewModelFactory),
                onOpenSubscriptionDetails = {
                    navController.navigate(ModalDestination.SUBSCRIPTION_DETAILS.route) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(TopLevelDestination.SETTINGS.route) {
            val metadata = rememberAppMetadata()
            SettingsRoute(
                viewModel =
                    viewModel(
                        factory =
                            remember(metadata) {
                                appGraph.settingsViewModelFactory(
                                    appVersion = metadata.first,
                                    dataDirectory = metadata.second,
                                )
                            },
                    ),
            )
        }
        composable(ModalDestination.ADD_CONFIG.route) { entry ->
            AddConfigDestination(
                entry = entry,
                navController = navController,
                appGraph = appGraph,
            )
        }
        composable(ModalDestination.QR_SCANNER.route) {
            QrScannerDestination(navController = navController)
        }
        composable(ModalDestination.SUBSCRIPTION_DETAILS.route) {
            SubscriptionDetailsDestination(navController = navController, appGraph = appGraph)
        }
    }
}

/** Single-instance top-level navigation that keeps per-tab state across switches. */
internal fun NavHostController.navigateToTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AddConfigDestination(
    entry: NavBackStackEntry,
    navController: NavHostController,
    appGraph: AppGraph,
) {
    val viewModel: AddConfigViewModel = viewModel(factory = appGraph.addConfigViewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val qrResult = entry.savedStateHandle.getStateFlow(QR_RESULT_KEY, EMPTY_QR_RESULT)
    val deepLinkUrl = entry.savedStateHandle.getStateFlow(DEEP_LINK_KEY, EMPTY_DEEP_LINK)

    LaunchedEffect(deepLinkUrl) {
        deepLinkUrl.collect { value ->
            if (value.isNotEmpty()) {
                // Consume immediately so a recreated entry cannot replay the link.
                entry.savedStateHandle[DEEP_LINK_KEY] = EMPTY_DEEP_LINK
                viewModel.onDeepLinkImported(value)
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                AddConfigEffect.Close -> navController.popBackStack()
                AddConfigEffect.OpenQrScanner -> {
                    navController.navigate(ModalDestination.QR_SCANNER.route) { launchSingleTop = true }
                }
            }
        }
    }
    LaunchedEffect(qrResult) {
        qrResult.collect { value ->
            if (value.isNotEmpty()) {
                // Consume immediately so a recreated entry cannot replay the scan.
                entry.savedStateHandle[QR_RESULT_KEY] = EMPTY_QR_RESULT
                viewModel.onQrScanned(value)
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .systemBarsPadding(),
    ) {
        AddConfigScreen(state = state, onEvent = viewModel::onEvent)
    }
}

@Composable
private fun QrScannerDestination(navController: NavHostController) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .systemBarsPadding(),
    ) {
        QrScannerRoute(
            onScanned = { value ->
                navController.previousBackStackEntry?.savedStateHandle?.set(QR_RESULT_KEY, value)
                navController.popBackStack()
            },
            onCancel = { navController.popBackStack() },
        )
    }
}

@Composable
private fun SubscriptionDetailsDestination(
    navController: NavHostController,
    appGraph: AppGraph,
) {
    val viewModel: SubscriptionDetailsViewModel =
        viewModel(factory = appGraph.subscriptionDetailsViewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Back navigation fires from the screen itself (back icon or after the
    // subscription is cancelled and the page becomes unavailable).
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                SubscriptionDetailsEffect.Close -> navController.popBackStack()
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .systemBarsPadding(),
    ) {
        SubscriptionDetailsScreen(state = state, onEvent = viewModel::onEvent)
    }
}

@Composable
private fun rememberAppMetadata(): Pair<String, String> {
    val context = LocalContext.current
    return remember {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val dataDirectory = context.applicationInfo.dataDir ?: context.filesDir.absolutePath
        packageInfo.versionName.orEmpty() to dataDirectory
    }
}
