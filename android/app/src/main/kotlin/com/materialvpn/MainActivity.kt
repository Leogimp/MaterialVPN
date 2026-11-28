package com.materialvpn

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.materialvpn.ui.MigrationStatusScreen
import com.materialvpn.ui.theme.MaterialVpnTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialVpnTheme {
                MigrationStatusScreen()
            }
        }
    }
}
