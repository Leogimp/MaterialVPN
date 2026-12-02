package com.materialvpn.platform

import android.content.Intent

sealed interface VpnConsentResult {
    data object Granted : VpnConsentResult

    data object Denied : VpnConsentResult

    data class BlockedByAlwaysOn(
        val app: AlwaysOnVpnApp,
    ) : VpnConsentResult
}

/**
 * Process-wide coordinator for the system VPN consent dialog. Every connect
 * path (home orb, config rows, future tiles) funnels through here, so the
 * first connection always surfaces the dialog exactly once and the outcome —
 * including across activity recreation while the dialog is open — returns to
 * the caller that started the flow.
 *
 * MainActivity arms it with an activity-result launcher; without one
 * (unit tests) a request reports denied instead of stalling.
 */
class VpnConsentFlow(
    private val alwaysOnVpnAppProvider: () -> AlwaysOnVpnApp? = { null },
) {
    private var launcher: ((Intent) -> Unit)? = null
    private var pendingResult: ((VpnConsentResult) -> Unit)? = null

    /** True while the system dialog is (or may be) on screen. */
    val isPending: Boolean
        get() = pendingResult != null

    fun attachLauncher(launcher: ((Intent) -> Unit)?) {
        this.launcher = launcher
    }

    fun launch(
        intent: Intent,
        onResult: (VpnConsentResult) -> Unit,
    ) {
        val target = launcher
        if (target == null) {
            onResult(VpnConsentResult.Denied)
            return
        }
        pendingResult = onResult
        target(intent)
    }

    /** Called from the activity-result callback registered in MainActivity. */
    fun onLauncherResult(granted: Boolean) {
        val result = pendingResult ?: return
        pendingResult = null
        val consentResult =
            when {
                granted -> VpnConsentResult.Granted
                else -> alwaysOnVpnAppProvider()?.let(VpnConsentResult::BlockedByAlwaysOn) ?: VpnConsentResult.Denied
            }
        result(consentResult)
    }
}
