package com.materialvpn.platform

import android.content.Intent
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.ConfigRepository
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.repository.SettingsRepository
import com.materialvpn.core.domain.tunnel.TunnelController
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.util.configWarning
import com.materialvpn.core.domain.util.selectedProfile

/**
 * Completes the tunnel notification's post-stop ("Disconnected") Connect
 * action through the application-scope [TunnelController]. The service
 * cannot reconnect on its own — the start request, and with it the session
 * secrets, is wiped on teardown — so the notification starts the app's
 * connect pipeline instead, with the same guard rails as the Home orb and
 * the Quick Settings tile:
 *
 * - no-op while a session is already running or stopping;
 * - no-op for a profile flagged with a config warning: [openApp] runs so the
 *   warning dialog and the connect-anyway choice (which live in the app) can
 *   handle it;
 * - ERROR/REVOKED states are reset first, mirroring the Home retry path;
 * - a missing VPN consent goes to [consentDialogLauncher] (the system dialog
 *   over the shade; like the tile, the next tap then connects) and falls
 *   back to [openApp] when that is unavailable.
 */
class NotificationConnectStarter(
    private val tunnelController: TunnelController,
    private val configRepository: ConfigRepository,
    private val settingsRepository: SettingsRepository? = null,
    private val consentIntentProvider: (() -> Intent?)? = null,
) {
    /**
     * One connect attempt. The system edges are injected so unit tests can
     * fake the consent dialog and the app launch.
     */
    suspend fun connect(
        consentDialogLauncher: ((Intent) -> Unit)? = null,
        openApp: () -> Unit = {},
    ) {
        when (tunnelController.state.value) {
            TunnelState.PREPARING,
            TunnelState.CONNECTING,
            TunnelState.CONNECTED,
            TunnelState.RECONNECTING,
            TunnelState.STOPPING,
            -> return

            TunnelState.ERROR,
            TunnelState.REVOKED,
            ->
                // Starting from these states fails until reset, mirroring the
                // Home screen's retry path.
                tunnelController.reset()

            TunnelState.DISCONNECTED -> Unit
        }
        val selected =
            (configRepository.state.value as? ConfigDataState.Ready)
                ?.library
                ?.selectedProfile() ?: return
        if (selected.profile.configWarning() != null) {
            openApp()
            return
        }
        val settings =
            (settingsRepository?.state?.value as? SettingsDataState.Ready)?.settings ?: AppSettings()
        when (tunnelController.start(selected.profile, settings)) {
            is TunnelStartResult.Started -> Unit
            TunnelStartResult.NeedsVpnConsent -> {
                val consent = consentIntentProvider?.invoke()
                if (consent != null && consentDialogLauncher != null) {
                    consentDialogLauncher(consent)
                } else {
                    // The app surfaces the consent dialog with a grant-retry
                    // (VpnConsentFlow); the notification cannot.
                    openApp()
                }
            }
            is TunnelStartResult.Failed -> Unit
        }
    }
}
