package com.materialvpn.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.ui.accessibility.rememberReducedMotion
import com.materialvpn.ui.theme.Dimens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.random.Random

/** Windows parity: M3 extra-long1 duration for a deliberate, expressive morph. */
private const val MORPH_DURATION_MS = 700

/** The pulse bottoms out (and the geometry swaps) at 45% of the morph. */
private const val SHAPE_SWAP_FRACTION = 0.45f

/** Windows orb glyph is 56px inside the 164px orb. */
private val OrbGlyphSize = 56.dp

/** Sine ease-in-out: rest → peak speed at the center → rest, like the Windows spin. */
private val SineEaseInOut = Easing { t -> (-(cos(PI * t) - 1.0) / 2.0).toFloat() }

/** Quadratic ease-in-out used between the pulse keyframes. */
private val QuadraticEaseInOut =
    Easing { t ->
        if (t < 0.5f) 2f * t * t else 1f - 2f * (1f - t) * (1f - t)
    }

/** Presses on these states replay the previous morph backwards (Windows `turningOff`). */
private fun TunnelState.togglesOff(): Boolean =
    this == TunnelState.CONNECTED ||
        this == TunnelState.PREPARING ||
        this == TunnelState.CONNECTING ||
        this == TunnelState.RECONNECTING

/** Morph bookkeeping that survives recomposition and mid-animation re-presses. */
private class OrbMorphState {
    /** Logical shape: updated immediately so the next press builds on this one. */
    var shapeIndex by mutableIntStateOf(0)

    /** Visual shape: swaps at the pulse minimum, exactly like the Windows geometry swap. */
    var drawnShapeIndex by mutableIntStateOf(0)

    /** The shape the current morph came from; the reverse morph returns to it. */
    var previousIndex by mutableIntStateOf(0)

    var lastSpinDirection = 1f

    val rotation = Animatable(0f)
    val pulse = Animatable(1f)
    var morphJob: Job? = null
}

/**
 * The connect orb: a 164dp M3 expressive shape container. Surface-container
 * filled while off, primary-filled while connected, with an upright power glyph. Every press
 * spins the orb a full revolution (700ms, sine ease-in-out) with a springy
 * 1 → 0.68 → 1.06 → 1 scale pulse, and the shape swaps at the pulse minimum so
 * the change reads as one continuous spin. Disconnecting replays the previous
 * morph backwards (opposite spin, back to the previous shape). Reduced motion
 * swaps the shape instantly. Re-presses restart the morph from the current
 * rotation and scale instead of snapping back.
 */
@Composable
fun OrbVisual(
    tunnelState: TunnelState,
    contentDescription: String,
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val turningOff = tunnelState.togglesOff()
    val morph = remember { OrbMorphState() }
    val scope = rememberCoroutineScope()

    fun startMorph(
        next: Int,
        direction: Float,
    ) {
        morph.shapeIndex = next
        morph.morphJob?.cancel()
        if (reducedMotion) {
            // reduced motion: swap instantly, keep the current rotation
            scope.launch { morph.pulse.snapTo(1f) }
            morph.drawnShapeIndex = next
            return
        }
        morph.morphJob =
            scope.launch {
                val swap =
                    launch {
                        delay((MORPH_DURATION_MS * SHAPE_SWAP_FRACTION).toLong())
                        // a newer press already took over via morphJob cancel
                        morph.drawnShapeIndex = next
                    }
                // spin direction is chosen by the caller: random when connecting,
                // the exact opposite of the last spin when disconnecting (replay)
                launch {
                    morph.rotation.animateTo(
                        targetValue = morph.rotation.value + 360f * direction,
                        animationSpec = tween(MORPH_DURATION_MS, easing = SineEaseInOut),
                    )
                }
                val startScale = morph.pulse.value
                morph.pulse.animateTo(
                    targetValue = 1f,
                    animationSpec =
                        keyframes {
                            durationMillis = MORPH_DURATION_MS
                            startScale at 0
                            0.68f at (MORPH_DURATION_MS * SHAPE_SWAP_FRACTION).toInt() using QuadraticEaseInOut
                            1.06f at (MORPH_DURATION_MS * 0.8f).toInt() using QuadraticEaseInOut
                            1f at MORPH_DURATION_MS using QuadraticEaseInOut
                        },
                )
                swap.join()
            }
    }

    val shape = OrbShapes.all[morph.drawnShapeIndex]
    val path = remember(morph.drawnShapeIndex) { OrbShapes.all[morph.drawnShapeIndex].toComposePath() }
    val weight = shape.weight.toFloat()
    val rotation = morph.rotation.value
    val pulse = morph.pulse.value

    // surfaceContainerHigh while off (clearly visible against the dark
    // background), primary while connected: no stroke, no gradient
    val fillColor =
        if (tunnelState == TunnelState.CONNECTED) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val glyphTint =
        if (tunnelState == TunnelState.CONNECTED) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.primary
        }

    Box(
        modifier =
            modifier
                .size(Dimens.OrbSize)
                .semantics { this.contentDescription = contentDescription }
                .clickable(
                    enabled = tunnelState != TunnelState.STOPPING,
                    onClickLabel = onClickLabel,
                    role = Role.Button,
                    // No indication: the default ripple is a square matching the
                    // rectangular layout bounds, not the orb silhouette. The spin +
                    // pulse morph is the press feedback instead. Accessibility is
                    // untouched (role, click label, content description remain).
                    indication = null,
                    interactionSource = null,
                ) {
                    // Turning the VPN off replays the previous morph backwards: the
                    // orb spins the opposite way and returns to the shape it came
                    // from, instead of rolling a fresh random shape.
                    val next: Int
                    val direction: Float
                    if (turningOff) {
                        next =
                            if (morph.previousIndex != morph.shapeIndex) {
                                morph.previousIndex
                            } else {
                                OrbShapes.nextIndex(morph.shapeIndex)
                            }
                        direction = -morph.lastSpinDirection
                    } else {
                        morph.previousIndex = morph.shapeIndex
                        next = OrbShapes.nextIndex(morph.shapeIndex)
                        direction = if (Random.nextInt(2) == 0) 1f else -1f
                    }
                    morph.lastSpinDirection = direction
                    startMorph(next, direction)
                    onClick()
                },
    ) {
        Canvas(modifier = Modifier.size(Dimens.OrbSize)) {
            // The path lives in a 0..100 design box centered on (50, 50). Shift it
            // by (center - 50) in design units *inside* the scale so the design
            // center lands exactly on the canvas center; the pulse and spin then
            // pivot about the canvas center and the silhouette stays centered.
            val s = size.minDimension / 100f * weight * pulse
            rotate(degrees = rotation, pivot = center) {
                scale(scale = s, pivot = center) {
                    translate(left = center.x - 50f, top = center.y - 50f) {
                        drawPath(path = path, color = fillColor)
                    }
                }
            }
        }
        // the glyph rides the pulse + weight (its proportion to the silhouette is
        // constant) but never rotates, staying upright
        Icon(
            imageVector = Icons.Rounded.Power,
            contentDescription = null,
            tint = glyphTint,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .size(OrbGlyphSize)
                    .graphicsLayer {
                        scaleX = weight * pulse
                        scaleY = weight * pulse
                    },
        )
    }
}

private fun OrbShape.toComposePath(): Path =
    Path().apply {
        moveTo(startX, startY)
        for (segment in segments) {
            when (segment) {
                is OrbSegment.Line -> lineTo(segment.x, segment.y)
                is OrbSegment.Quad ->
                    quadraticBezierTo(segment.controlX, segment.controlY, segment.endX, segment.endY)
                is OrbSegment.Cubic ->
                    cubicTo(segment.c1x, segment.c1y, segment.c2x, segment.c2y, segment.endX, segment.endY)
            }
        }
        close()
    }
