package com.materialvpn.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Shared page scaffold for screens with a top app bar. The scaffold container
 * and the bar are transparent so the title bar and status-bar area blend
 * seamlessly with the page background instead of drawing a separate surface
 * fill; titles, navigation icons, bar/safe-area insets, and the content
 * padding keep their Material defaults.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnScaffold(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { navigationIcon?.invoke() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        bottomBar = bottomBar ?: {},
        content = content,
    )
}
