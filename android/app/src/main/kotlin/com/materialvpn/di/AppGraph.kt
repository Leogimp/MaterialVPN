package com.materialvpn.di

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialvpn.feature.addconfig.AddConfigViewModel
import com.materialvpn.feature.configs.ConfigsViewModel
import com.materialvpn.feature.home.HomeViewModel
import com.materialvpn.feature.plans.PlansViewModel
import com.materialvpn.feature.plans.SubscriptionDetailsViewModel
import com.materialvpn.feature.settings.SettingsViewModel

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

    val plansViewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                PlansViewModel(
                    settingsRepository = container.settingsRepository,
                )
            }
        }

    val subscriptionDetailsViewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer {
                SubscriptionDetailsViewModel(
                    settingsRepository = container.settingsRepository,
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
                    appVersion = appVersion,
                    dataDirectory = dataDirectory,
                    onNotificationPreferenceChanged = container::applyNotificationPreference,
                    updateState = container.updateState,
                    checkForUpdates = container::checkForUpdates,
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
