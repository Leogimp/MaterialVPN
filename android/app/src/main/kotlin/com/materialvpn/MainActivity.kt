package com.materialvpn

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialvpn.core.domain.model.ThemeColor
import com.materialvpn.core.domain.repository.SettingsDataState
import com.materialvpn.core.domain.util.DeepLinkParser
import com.materialvpn.ui.navigation.MaterialVpnApp
import com.materialvpn.ui.theme.MaterialVpnTheme

class MainActivity : ComponentActivity() {
    private val appGraph get() = (application as MaterialVpnApplication).appGraph

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLink(intent)
        val appGraph = this.appGraph
        val consentLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                appGraph.container.vpnConsentFlow.onLauncherResult(result.resultCode == Activity.RESULT_OK)
            }
        appGraph.container.vpnConsentFlow.attachLauncher { intent -> consentLauncher.launch(intent) }
        setContent {
            val settingsState by appGraph.container.settingsRepository.state
                .collectAsStateWithLifecycle()
            val themeColor =
                (settingsState as? SettingsDataState.Ready)?.settings?.themeColor ?: ThemeColor.DYNAMIC
            MaterialVpnTheme(themeColor = themeColor) {
                val windowSizeClass = calculateWindowSizeClass(this)
                MaterialVpnApp(appGraph = appGraph, windowSizeClass = windowSizeClass)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The app may already be running when a subscription page hands over a
        // link; the standard launch mode recreates the activity, but reuse the
        // same path in case the intent is delivered to the existing one.
        handleDeepLink(intent)
    }

    /** `materialvpn://add-sub?url=...` queues the link for the Add Config screen. */
    private fun handleDeepLink(intent: Intent?) {
        val link = DeepLinkParser.parse(intent?.data?.toString()) ?: return
        appGraph.container.deepLinkState.offer(link)
    }
}
