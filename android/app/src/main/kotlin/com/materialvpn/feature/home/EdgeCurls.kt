package com.materialvpn.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.Stroke
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.ui.accessibility.rememberReducedMotion

@Composable
fun EdgeCurls(
    tunnelState: TunnelState,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val connected = tunnelState == TunnelState.CONNECTED
    val progress by animateFloatAsState(
        targetValue = if (connected) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 700),
        label = "curls",
    )
    val color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val path = Path()
        path.moveTo(0f, h * 0.2f)
        path.cubicTo(w * 0.15f, h * 0.1f, w * 0.3f, h * 0.35f, w * 0.2f * progress + 10f, h * 0.5f)
        drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        val path2 = Path()
        path2.moveTo(w, h * 0.8f)
        path2.cubicTo(w * 0.85f, h * 0.9f, w * 0.7f, h * 0.65f, w - (w * 0.2f * progress + 10f), h * 0.5f)
        drawPath(path2, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
    }
}