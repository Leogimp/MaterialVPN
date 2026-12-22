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
import com.materialvpn.core.tunnel.engine.TunnelVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles the Connect action on the tunnel notification's post-stop
 * ("Disconnected") entry. The service cannot reconnect on its own — the start
 * request, and with it the session secrets, is wiped on teardown — so the
 * action opens the app and this coordinator finishes the connect here with the
 * same guard rails as the Home orb:
 *
 * - no-op while a session is already running or stopping;
 * - no-op for a profile flagged with a config warning (the warning dialog and
 *   the connect-anyway choice live on the Home screen, which is open now);
 * - ERROR/REVOKED states are reset first, mirroring the Home retry path;
 * - a missing VPN consent goes through the shared [VpnConsentFlow], and a
 *   grant resumes the pending connect exactly once.
 */
class NotificationConnectRequestor(
    private val tunnelController: TunnelController,
    private val configRepository: ConfigRepository,
    private val settingsRepository: SettingsRepository? = null,
    private val consentFlow: VpnConsentFlow? = null,
    private val consentIntentProvider: (() -> Intent?)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    /** Runs the connect request carried by the activity intent, if any. */
    fun handle(intent: Intent?) {
        handle(intent?.action)
    }

    /** String seam so the action gate stays unit-testable without Android mocks. */
    fun handle(action: String?) {
        if (action != TunnelVpnService.ACTION_NOTIFICATION_CONNECT) return
        request()
    }

    /** One connect attempt; also the retry after a granted consent dialog. */
    fun request() {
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
        if (selected.profile.configWarning() != null) return
        val settings =
            (settingsRepository?.state?.value as? SettingsDataState.Ready)?.settings ?: AppSettings()
        scope.launch {
            when (tunnelController.start(selected.profile, settings)) {
                is TunnelStartResult.Started -> Unit
                TunnelStartResult.NeedsVpnConsent -> {
                    val consent = consentIntentProvider?.invoke()
                    if (consent != null) {
                        consentFlow?.launch(consent, ::onConsentResult)
                    }
                }
                is TunnelStartResult.Failed -> Unit
            }
        }
    }

    private fun onConsentResult(result: VpnConsentResult) {
        // A grant resumes the connect; anything else is surfaced by Home when
        // the user taps the orb themselves.
        if (result == VpnConsentResult.Granted) request()
    }
}
