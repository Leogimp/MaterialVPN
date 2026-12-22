package com.materialvpn.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.materialvpn.MaterialVpnApplication
import com.materialvpn.R
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.repository.ConfigDataState
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.tunnel.TunnelStartResult
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.core.domain.util.configWarning
import com.materialvpn.core.domain.util.selectedProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile — the "VPN shortcut in the control panel". The user
 * adds it once from the tile picker (long-press the quick settings panel)
 * and it then toggles the tunnel from any screen.
 *
 * It drives the same application-scope [com.materialvpn.core.domain.tunnel.TunnelController]
 * the Home screen drives, so consent handling, service launch and event
 * adoption behave identically no matter which surface starts the session:
 *
 * - Connected or starting: tapping stops the tunnel.
 * - Disconnected: tapping starts the selected profile; without one the tile
 *   renders unavailable.
 * - Missing VPN consent: the system consent dialog is launched straight from
 *   the tile; the session is not auto-started after the grant — the next tap
 *   starts it with consent in place.
 * - A profile flagged with a config warning opens the app instead, where the
 *   warning dialog and the connect-anyway choice live.
 */
class VpnTileService : TileService() {
    private val container by lazy { (application as MaterialVpnApplication).appGraph.container }

    /** Tile callbacks and controller calls run on the main thread. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        stateJob?.cancel()
        stateJob =
            scope.launch {
                container.tunnelController.state.collect { render(it) }
            }
    }

    override fun onStopListening() {
        stateJob?.cancel()
        stateJob = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { toggle() }
        } else {
            toggle()
        }
    }

    private fun render(state: TunnelState) {
        val tile = qsTile ?: return
        val starting =
            state == TunnelState.PREPARING ||
                state == TunnelState.CONNECTING ||
                state == TunnelState.RECONNECTING
        tile.state =
            when {
                state == TunnelState.CONNECTED || starting -> Tile.STATE_ACTIVE
                selectedProfileOrNull() != null -> Tile.STATE_INACTIVE
                else -> Tile.STATE_UNAVAILABLE
            }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle =
                getString(
                    when (state) {
                        TunnelState.CONNECTED -> R.string.tile_connected
                        TunnelState.PREPARING, TunnelState.CONNECTING, TunnelState.RECONNECTING ->
                            R.string.tile_connecting
                        TunnelState.STOPPING -> R.string.tile_disconnecting
                        TunnelState.ERROR, TunnelState.REVOKED -> R.string.tile_error
                        TunnelState.DISCONNECTED -> R.string.tile_disconnected
                    },
                )
        }
        tile.updateTile()
    }

    /** Same guard rails as the Home screen's toggle: no double stop, no dead retry. */
    private fun toggle() {
        val controller = container.tunnelController
        scope.launch {
            when (controller.state.value) {
                // A stop is already running; starting over it would fight it.
                TunnelState.STOPPING -> Unit
                TunnelState.DISCONNECTED -> startTunnel()
                TunnelState.ERROR, TunnelState.REVOKED -> {
                    // Starting from these states fails until reset, mirroring
                    // the Home screen's retry path.
                    controller.reset()
                    startTunnel()
                }
                else -> controller.stop()
            }
        }
    }

    private suspend fun startTunnel() {
        val controller = container.tunnelController
        val selected = selectedProfileOrNull() ?: return
        if (selected.profile.configWarning() != null) {
            appLaunchIntent()?.let(::launchActivity)
            return
        }
        when (controller.start(selected.profile, currentSettings())) {
            is TunnelStartResult.Started -> Unit
            TunnelStartResult.NeedsVpnConsent -> {
                val consent = container.realTunnelController?.consumeConsentIntent()
                if (consent != null) {
                    launchActivity(consent)
                } else {
                    appLaunchIntent()?.let(::launchActivity)
                }
            }
            is TunnelStartResult.Failed -> Unit
        }
    }

    private fun selectedProfileOrNull() =
        (container.configRepository.state.value as? ConfigDataState.Ready)
            ?.library
            ?.selectedProfile()

    private fun currentSettings(): AppSettings {
        val ready = container.settingsRepository.state.value
        return (ready as? SettingsDataState.Ready)?.settings ?: AppSettings()
    }

    private fun appLaunchIntent(): Intent? = packageManager.getLaunchIntentForPackage(packageName)

    /**
     * Tiles can only launch activities; both the system VPN consent dialog
     * and the app's launch intent go through this seam. NEW_TASK matters for
     * the consent dialog: without it One UI destroys the dialog activity
     * within a moment of the tap, so the consent prompt never becomes
     * visible.
     */
    private fun launchActivity(intent: Intent) {
        val launch = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        0,
                        launch,
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            } else {
                // Pre-34 only offers the Intent overload; the lint check cannot
                // see the API-34 guard, so silence it here instead of globally.
                @SuppressLint("StartActivityAndCollapseDeprecated")
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launch)
            }
        } catch (_: Exception) {
            // Nothing else the tile can do without an activity launch.
        }
    }
}
