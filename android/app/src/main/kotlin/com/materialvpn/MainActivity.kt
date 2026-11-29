package com.materialvpn

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import com.materialvpn.ui.navigation.MaterialVpnApp
import com.materialvpn.ui.theme.MaterialVpnTheme

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appGraph = (application as MaterialVpnApplication).appGraph
        setContent {
            MaterialVpnTheme {
                val windowSizeClass = calculateWindowSizeClass(this)
                MaterialVpnApp(appGraph = appGraph, windowSizeClass = windowSizeClass)
            }
        }
    }
}
