package com.materialvpn.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.materialvpn.R

/** Top-level destinations shown in the adaptive navigation surface. */
enum class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    HOME(route = "home", labelRes = R.string.nav_home, icon = Icons.Rounded.Home),
    CONFIGS(route = "configs", labelRes = R.string.nav_configs, icon = Icons.AutoMirrored.Rounded.ListAlt),
    STATS(route = "stats", labelRes = R.string.nav_stats, icon = Icons.Rounded.Insights),
    SETTINGS(route = "settings", labelRes = R.string.nav_settings, icon = Icons.Rounded.Settings),
}
