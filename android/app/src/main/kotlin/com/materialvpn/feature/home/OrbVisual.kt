package com.materialvpn.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.ui.accessibility.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun OrbVisual(
    tunnelState: TunnelState,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val target = if (tunnelState == TunnelState.CONNECTED) 1f else 0f
    val progress by animateFloatAsState(
        targetValue = if (reducedMotion) target else target,
        animationSpec = tween(if (reducedMotion) 0 else 900),
        label = "orbProgress",
    )
    val shapeIndex = remember { (0..17).random() }
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Canvas(
        modifier =
            modifier
                .size(220.dp)
                .aspectRatio(1f)
                .semantics { this.contentDescription = contentDescription }
                .clickable(enabled = tunnelState != TunnelState.STOPPING, onClick = onClick),
    ) {
        val center = this.center
        val radius = size.minDimension / 2.4f
        val path = Path()
        val points = 18
        for (i in 0 until points) {
            val angle = (i.toFloat() / points) * 2f * PI.toFloat()
            val base = radius + (sin(angle * 3f + shapeIndex) * radius * 0.18f * progress)
            val x = center.x + cos(angle) * base
            val y = center.y + sin(angle) * base
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(
            path = path,
            brush =
                Brush.radialGradient(
                    colors = listOf(primary, tertiary),
                    center = center,
                    radius = radius * 1.4f,
                ),
        )
        drawPath(
            path = path,
            color = Color.White.copy(alpha = 0.25f),
            style = Stroke(width = 2.dp.toPx()),
        )
    }
}
