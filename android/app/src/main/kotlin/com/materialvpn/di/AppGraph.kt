package com.materialvpn.di

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialvpn.core.tunnel.engine.RealTunnelController
import com.materialvpn.feature.addconfig.AddConfigViewModel
import com.materialvpn.feature.configs.ConfigsViewModel
import com.materialvpn.feature.home.HomeViewModel
import com.materialvpn.feature.settings.SettingsViewModel
import com.materialvpn.feature.stats.StatsViewModel

/**
 * Binds application-scope collaborators to the feature ViewModels. Each factory
 * creates destination-scoped ViewModels; the Add Config draft survives
 * navigation and process death through the entry's `SavedStateHandle`.
 */
class AppGraph(
    val container: AppContainer,
) {
    val homeViewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                HomeViewModel(
                    configRepository = container.configRepository,
                    settingsRepository = container.settingsRepository,
                    tunnelController = container.tunnelController,
                    tunnelStatsSource = container.tunnelStatsSource,
                    consentIntentProvider = { container.realTunnelController?.consumeConsentIntent() },
                    consentFlow = container.vpnConsentFlow,
                )
            }
        }

    val configsViewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                ConfigsViewModel(
                    configRepository = container.configRepository,
                    tunnelController = container.tunnelController,
                    profilePinger = container.profilePinger,
                    settingsRepository = container.settingsRepository,
                    consentIntentProvider = { container.realTunnelController?.consumeConsentIntent() },
                    consentFlow = container.vpnConsentFlow,
                )
            }
        }

    val statsViewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                StatsViewModel(
                    tunnelController = container.tunnelController,
                    statsSource = container.tunnelStatsSource,
                    configRepository = container.configRepository,
                    elapsedTimeClock = SystemElapsedClock,
                )
            }
        }

    fun settingsViewModelFactory(
        appVersion: String,
        dataDirectory: String,
    ): ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                SettingsViewModel(
                    settingsRepository = container.settingsRepository,
                    tunnelMode = container.tunnelController.mode,
                    engineAvailable = (container.tunnelController as? RealTunnelController)?.engineAvailable ?: false,
                    appVersion = appVersion,
                    dataDirectory = dataDirectory,
                )
            }
        }

    val addConfigViewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                AddConfigViewModel(
                    savedStateHandle = createSavedStateHandle(),
                    importSource = container.configImportSource,
                    importConfigUseCase = container.importConfigUseCase,
                )
            }
        }
}
