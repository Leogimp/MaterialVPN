package com.materialvpn.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.ui.accessibility.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/** Windows parity: 700ms draw/retract, synced with the orb's spin duration. */
internal const val CURL_DURATION_MS = 700

/**
 * Decorative zone: the curls stay behind the orb, as fractions of the full
 * screen height — below the status header and above the bottom cards, so they
 * never overlap real content.
 */
internal const val CURL_ZONE_TOP_FRACTION = 0.22f
internal const val CURL_ZONE_BOTTOM_FRACTION = 0.60f

/**
 * The decorative zone band in pixels for a canvas of [height], inset by
 * [insetPx] on both sides. Curls are constrained to this band geometrically —
 * no clipping — so insetting by half the stroke keeps even the round caps
 * smoothly inside the zone.
 */
internal fun curlZoneRange(
    height: Float,
    insetPx: Float = 0f,
): ClosedFloatingPointRange<Float> =
    (CURL_ZONE_TOP_FRACTION * height + insetPx)..(CURL_ZONE_BOTTOM_FRACTION * height - insetPx)

/**
 * Bend anchors are kept this fraction of the band away from its edges, so a
 * clamped anchor never sits exactly on the edge — there its clamped spline
 * tangent would scale to zero and put a kink in the curve.
 */
internal const val CURL_ZONE_MARGIN_FRACTION = 0.08f

/** Windows curls: 15px stroke at 12% opacity. */
internal val CurlStrokeWidth = 15.dp

/**
 * Minimum bend depth, in DIP. Kept well below the Windows 30 DIP floor so
 * some curls bend much more gently — a nearly straight stroke is allowed —
 * while the arc-length floor below keeps even the gentlest curl long.
 */
internal val CurlMinBendDepth = 12.dp

/**
 * Explicit bottom limit on the rendered arc length of every curl, in DIP.
 * Enforced after all geometric constraints (zone clamping, bend flooring,
 * vertical walk) have shaped the route: a route that comes out too short is
 * grown back up — deeper bends first, then a wider vertical excursion — while
 * every point is kept inside the decorative zone, so no curl is ever too
 * short, nothing is clipped, and the curve stays smooth and rounded.
 */
internal val CurlMinArcLength = 220.dp

/**
 * Hard cap on how deep enforcement may push a bend, as a fraction of the
 * canvas width: the arc-length floor is satisfied well below this cap for
 * every realistic canvas, and the cap keeps even an enforced curl from
 * sweeping across the screen.
 */
internal const val CURL_MAX_DEPTH_FRACTION = 0.5f

/**
 * Safety margin the arc-length enforcement actually targets on the anchor
 * polyline: spline smoothing and the rounding arcs can shave off a few percent
 * of the rendered length, so the anchors are grown to [CurlMinArcLength] times
 * this factor and the rendered curve still clears the floor.
 */
internal const val CURL_ARC_LENGTH_SAFETY = 1.2f

/**
 * Sharpest turn (degrees) between the two legs of an anchor the spline may
 * keep as a single point. Sharper turns — up to and including the out-and-back
 * reversal of a pronounced bend — are replaced by a tangent-continuous
 * rounding arc, so every rendered turn stays rounded no matter how pronounced
 * the bend is.
 */
internal const val CURL_MAX_ANCHOR_TURN_DEG = 120f

/**
 * Turns sharper than this (degrees, up to the 180 reversal) are treated as
 * near-reversals: their rounding arc is a U-turn, whose apex the band edge
 * can pinch.
 */
internal const val CURL_REVERSAL_TURN_DEG = 165f

/**
 * Predicted apex radius (px) a near-reversal's U-turn must keep: a U opening
 * toward a close band edge gets its lift capped, which pinches the apex into
 * a tight loop — the arc's reach is shrunk until the apex stays round.
 */
internal const val CURL_MIN_ROUNDING_RADIUS_PX = 12f

/**
 * A leg shorter than this fraction of both its neighbours is merged into a
 * single vertex: two bends at nearly the same spot read as one bend, and a
 * tiny leg would otherwise leave the spline tangent at the mercy of the
 * direction noise of a near-zero-length leg.
 */
internal const val CURL_MERGE_LEG_FRACTION = 0.3f

/** Sine ease-in-out: rest → peak speed at the center → rest, like the Windows curls. */
internal val CurlSineEaseInOut = Easing { t -> (-(cos(PI * t) - 1.0) / 2.0).toFloat() }

/**
 * Windows parity: a press on these states turns the tunnel off, so the curls
 * retract; any other press draws a fresh pair (the inverse of `turningOff`).
 */
private fun TunnelState.togglesOff(): Boolean =
    this == TunnelState.CONNECTED ||
        this == TunnelState.PREPARING ||
        this == TunnelState.CONNECTING ||
        this == TunnelState.RECONNECTING

/** One random bend of a curl: depth factor and vertical walk step. */
internal data class CurlBend(
    val depthFactor: Float,
    val yStep: Float,
)

/**
 * The random choices behind one curl, captured in normalized coordinates so the
 * same route can be replayed at any canvas size. Windows `RandomCurl`: the two
 * curls each get their own roll on every connect press.
 */
internal data class CurlSpec(
    val maxDepthFraction: Float,
    val startYFraction: Float,
    val endYFraction: Float,
    val swapEnds: Boolean,
    val bends: List<CurlBend>,
) {
    /**
     * Resolves the spec to pixel points for a canvas of [width]×[height].
     * [minBendDepthPx] is the minimum bend depth in pixels. [yRange] is the
     * band every y coordinate — endpoints and bends alike — is clamped to, so
     * the route itself stays inside the decorative zone without any clipping.
     * [minArcLengthPx] is the explicit bottom limit on the route's arc length:
     * once the geometric constraints above have shaped the route, a route
     * shorter than it is grown back up — staying inside the band — so no curl
     * renders too short. `0` disables the floor (used by focused geometry
     * tests); the composable always passes [CurlMinArcLength].
     */
    fun points(
        width: Float,
        height: Float,
        fromLeft: Boolean,
        minBendDepthPx: Float = 30f,
        yRange: ClosedFloatingPointRange<Float> = curlZoneRange(height),
        minArcLengthPx: Float = 0f,
    ): List<Offset> {
        val maxDepth = width * maxDepthFraction
        var y0 = startYFraction * height
        var y1 = endYFraction * height
        if (swapEnds) {
            val swap = y0
            y0 = y1
            y1 = swap
        }
        y0 = y0.coerceIn(yRange)
        y1 = y1.coerceIn(yRange)

        // bends clamp into the band shrunk by a small margin: an anchor that
        // sits exactly on the edge would have its clamped spline tangent scale
        // to zero, which renders as a flat kink
        val margin = (yRange.endInclusive - yRange.start) * CURL_ZONE_MARGIN_FRACTION
        val walkRange = (yRange.start + margin)..(yRange.endInclusive - margin)

        // 1-2 gentle bends: depth follows a sine arc out to maxDepth and back,
        // while the vertical position does a small random walk — every press
        // differs, but the route stays smooth and inside the zone
        val points = mutableListOf(Offset(0f, y0))
        var y = y0
        bends.forEachIndexed { index, bend ->
            val t = (index + 1f) / (bends.size + 1f)
            val depth = max(minBendDepthPx, sin(t * PI).toFloat() * maxDepth * bend.depthFactor)
            y = (y + bend.yStep * height).coerceIn(walkRange)
            points += Offset(depth, y)
        }
        points += Offset(0f, y1.coerceIn(yRange))

        // arc-length floor, applied after every geometric constraint above:
        // the growth is capped and re-clamped into the band, so the enforced
        // route is still fully inside the decorative zone
        val enforced =
            enforceMinArcLength(
                points = points,
                minArcLengthPx = minArcLengthPx,
                yRange = walkRange,
                maxDepthPx = CURL_MAX_DEPTH_FRACTION * width,
            )

        return if (fromLeft) {
            enforced
        } else {
            enforced.map { point -> Offset(width - point.x, point.y) }
        }
    }
}

/** Total anchor arc length of a route: the sum of its leg lengths. */
internal fun polylineLength(points: List<Offset>): Float = points.zipWithNext { a, b -> (b - a).getDistance() }.sum()

/**
 * Grows a route until its arc length reaches [minArcLengthPx] (times a small
 * safety margin for the downstream spline smoothing), or until the geometry
 * allows no further growth. Runs after the geometric constraints: it only ever
 * moves interior bend anchors — re-clamping every moved anchor into [yRange] —
 * so the enforced route stays inside the decorative zone with its rounded
 * curvature intact.
 *
 * Depth is grown first: it has the most headroom (up to [maxDepthPx]) and
 * keeps the anchors away from the band edges, where a stacked hairpin would
 * pinch the rounding arc against the zone boundary. Only once every bend sits
 * at the depth cap does the growth widen the vertical excursion instead.
 */
internal fun enforceMinArcLength(
    points: List<Offset>,
    minArcLengthPx: Float,
    yRange: ClosedFloatingPointRange<Float>,
    maxDepthPx: Float,
): List<Offset> {
    if (points.size < 3 || minArcLengthPx <= 0f) return points
    val target = minArcLengthPx * CURL_ARC_LENGTH_SAFETY
    var current = points
    val edgeX = points.first().x
    val originY = points.first().y
    repeat(24) {
        val length = polylineLength(current)
        if (length >= target) return current
        val factor = (target / length).coerceAtMost(1.6f)
        val depthExhausted =
            current.drop(1).dropLast(1).all { abs(it.x - edgeX) >= maxDepthPx - 0.5f }
        current =
            current.mapIndexed { index, point ->
                when {
                    index == 0 || index == points.lastIndex -> point
                    !depthExhausted -> {
                        // deeper bend: scale the distance from the curl's own
                        // edge, capped so even an enforced curl stays shallow
                        val grownDepth =
                            ((point.x - edgeX) * factor).coerceIn(-maxDepthPx, maxDepthPx)
                        Offset(edgeX + grownDepth, point.y)
                    }
                    else -> {
                        // depth is maxed out: widen the vertical excursion,
                        // clamped back into the band
                        val spreadY = (originY + (point.y - originY) * factor).coerceIn(yRange)
                        Offset(point.x, spreadY)
                    }
                }
            }
    }
    return current
}

private fun nextFloatBetween(
    min: Float,
    max: Float,
    random: Random = Random,
): Float = min + random.nextFloat() * (max - min)

internal fun randomCurlSpec(random: Random = Random): CurlSpec =
    CurlSpec(
        // wide curvature range behind the orb: gentle rolls stay near the
        // edge, pronounced rolls sweep in to nearly half the width, so every
        // press looks clearly different and the curls read as long strokes
        maxDepthFraction = nextFloatBetween(0.14f, 0.46f, random),
        // start/end deeper inside the decorative zone band and further apart,
        // so the vertical span of the route — and with it its arc length —
        // is longer
        startYFraction = nextFloatBetween(0.24f, 0.44f, random),
        endYFraction = nextFloatBetween(0.40f, 0.58f, random),
        swapEnds = random.nextBoolean(),
        bends =
            List(random.nextInt(1, 3)) {
                CurlBend(
                    // the low end lets single bends fall to the depth floor
                    // for a much gentler curve
                    depthFactor = nextFloatBetween(0.55f, 1.00f, random),
                    // small steps keep the route smooth and well inside the band
                    yStep = nextFloatBetween(-0.20f, 0.20f, random),
                )
            },
    )

/** Turn between two leg directions, in degrees: 0 is straight, 180 a reversal. */
internal fun turnDegrees(
    u1: Offset,
    u2: Offset,
): Float {
    val dot = (u1.x * u2.x + u1.y * u2.y).coerceIn(-1f, 1f)
    return Math.toDegrees(acos(dot).toDouble()).toFloat()
}

/**
 * Merges vertex pairs joined by a leg much shorter than both neighbouring
 * legs. Two bends sitting at nearly the same depth with only a small walk
 * between them render as one bend anyway — keeping both makes the spline
 * tangent at each depend on the direction of a near-zero-length leg, which
 * reads as a hard corner.
 */
internal fun mergeShortLegs(points: List<Offset>): List<Offset> {
    var current = points
    var merged = true
    while (merged && current.size > 3) {
        merged = false
        for (i in 1 until current.lastIndex - 1) {
            val leg = (current[i + 1] - current[i]).getDistance()
            val prevLeg = (current[i] - current[i - 1]).getDistance()
            val nextLeg = (current[i + 2] - current[i + 1]).getDistance()
            if (leg < CURL_MERGE_LEG_FRACTION * min(prevLeg, nextLeg)) {
                current =
                    current.subList(0, i) +
                    listOf((current[i] + current[i + 1]) * 0.5f) +
                    current.subList(i + 2, current.size)
                merged = true
                break
            }
        }
    }
    return current
}

/**
 * One rounding arc: a cubic that starts at [t1] on the inbound leg and ends at
 * [t2] on the outbound leg, with both handles pushed forward along their own
 * leg directions ([entryDir]/[exitDir], unit) — so the curve meets both legs
 * tangent-continuously — and [t2] lifted sideways to open the U-turn of a
 * near-reversal into a rounded bend instead of a retraced needle. The lift is
 * capped so every arc point stays inside the decorative zone band; the arc's
 * depth is preserved (its apex reaches the bend vertex), so pronounced bends
 * stay pronounced — just rounded.
 */
internal data class CurlRoundingArc(
    val t1: Offset,
    val c1: Offset,
    val c2: Offset,
    val t2: Offset,
    val entryDir: Offset,
    val exitDir: Offset,
) {
    /** The arc as a cubic segment for the path builder. */
    fun segment(): List<Offset> = listOf(c1, c2, t2)
}

/**
 * Builds the rounding arc for the anchor [vertex] between [previous] and
 * [next], or null when its turn is gentle enough for the spline as-is.
 *
 * When [sharedEntry] is given (the previous anchor was rounded too), the arc
 * starts at that arc's exit point so the two arcs join tangent-continuously
 * with no kinkable straight run between them.
 *
 * The lift direction is chosen away from the entry tangent line — measured as
 * the signed perpendicular distance [d] of the on-leg exit point from it —
 * and, when the zone band blocks that side, flipped to whichever side the
 * band cap allows a larger final separation, so the U-turn never degenerates
 * into a needle even right at the zone edge. When the band edge is so close
 * that the capped lift would pinch a near-reversal's U apex tighter than
 * [CURL_MIN_ROUNDING_RADIUS_PX], the arc's reach is shrunk instead — the
 * apex radius of such a U grows as lift²/reach, so a smaller reach rounds it
 * back open while the bend's depth stays preserved.
 */
private fun roundingArc(
    previous: Offset,
    vertex: Offset,
    next: Offset,
    yBand: ClosedFloatingPointRange<Float>?,
    sharedEntry: CurlRoundingArc? = null,
): CurlRoundingArc? {
    val inLeg = vertex - previous
    val outLeg = next - vertex
    val inLen = inLeg.getDistance()
    val outLen = outLeg.getDistance()
    if (inLen < 1f || outLen < 1f) return null
    val u1 = inLeg / inLen
    val u2 = outLeg / outLen
    val turn = turnDegrees(u1, u2)
    if (turn <= CURL_MAX_ANCHOR_TURN_DEG) return null

    val baseReach = 0.5f * min(inLen, outLen)
    var scale = 1f
    var best: CurlRoundingArc? = null
    while (scale >= 0.05f) {
        val built =
            buildRoundingArc(previous, vertex, yBand, sharedEntry, u1, u2, baseReach * scale)
                ?: return best
        best = built.arc
        // only a band-capped lift pinches the apex: an uncapped lift scales
        // with reach, so shrinking reach would only tighten it further
        val liftCapped = built.separation < 0.75f * (baseReach * scale) - 0.01f
        val apexRadius = 0.15f * built.separation * built.separation / (baseReach * scale)
        if (turn <= CURL_REVERSAL_TURN_DEG ||
            !liftCapped ||
            apexRadius >= CURL_MIN_ROUNDING_RADIUS_PX
        ) {
            return built.arc
        }
        scale *= 0.8f
    }
    return best
}

/** A built arc together with the lift separation its exit point ended up with. */
private data class BuiltRoundingArc(
    val arc: CurlRoundingArc,
    val separation: Float,
)

private fun buildRoundingArc(
    previous: Offset,
    vertex: Offset,
    yBand: ClosedFloatingPointRange<Float>?,
    sharedEntry: CurlRoundingArc?,
    u1: Offset,
    u2: Offset,
    reach: Float,
): BuiltRoundingArc? {
    val perp = Offset(-u1.y, u1.x)
    val t1: Offset
    val entryDir: Offset
    if (sharedEntry != null) {
        t1 = sharedEntry.t2
        entryDir = sharedEntry.exitDir
    } else {
        t1 = vertex - u1 * reach
        entryDir = u1
    }
    val exitOnLeg = vertex + u2 * reach
    val v = exitOnLeg - t1
    // signed perpendicular distance of the on-leg exit from the entry line
    val d = u1.x * v.y - u1.y * v.x

    // keep the arc's control points and exit a hair inside the band: a point
    // sitting exactly on the edge would leave the next run's pinned tangent
    // no room, and the band clamp would scale that tangent to zero
    val bandTop = yBand?.endInclusive?.minus(1f) ?: Float.POSITIVE_INFINITY
    val bandBottom = yBand?.start?.plus(1f) ?: Float.NEGATIVE_INFINITY

    var handle = (4f / 3f) * reach
    if (yBand != null) {
        // the entry control runs `handle` forward from t1 along the entry leg
        if (entryDir.y > 1e-4f) {
            handle =
                if (sharedEntry != null) {
                    min(handle, (bandTop - t1.y) / entryDir.y)
                } else {
                    min(handle, reach + (bandTop - vertex.y) / entryDir.y)
                }
        } else if (entryDir.y < -1e-4f) {
            handle =
                if (sharedEntry != null) {
                    min(handle, (t1.y - bandBottom) / (-entryDir.y))
                } else {
                    min(handle, reach + (vertex.y - bandBottom) / (-entryDir.y))
                }
        }
        if (handle < 0.2f * reach) return null
    }

    val wanted = 0.75f * reach

    // band-capped lift capacity for one side: the lifted exit point and the
    // exit control must both keep their y inside the band
    fun liftCapacity(side: Float): Float {
        if (yBand == null) return wanted
        val n = perp * side

        fun cap(fixedYOffset: Float): Float =
            when {
                n.y > 1e-4f -> (bandTop - vertex.y - fixedYOffset) / n.y
                n.y < -1e-4f -> (bandBottom - vertex.y - fixedYOffset) / n.y
                else -> Float.POSITIVE_INFINITY
            }

        var s = min(min(wanted, cap(u2.y * reach)), cap(u2.y * (reach - handle)))
        if (s < 0.05f * reach) return 0f
        // the exit control couples handle and lift; shrink the lift until it fits
        for (attempt in 0 until 50) {
            val controlY = vertex.y + u2.y * (reach - handle) + n.y * s
            if (controlY <= bandTop && controlY >= bandBottom) break
            s *= 0.85f
            if (s < 0.05f * reach) return 0f
        }
        return s
    }

    val capacityOut = liftCapacity(1f)
    val capacityIn = liftCapacity(-1f)
    val separationOut = abs(d + capacityOut)
    val separationIn = abs(d - capacityIn)
    val side: Float
    var separation: Float
    if (separationOut >= separationIn && (capacityOut > 0f || capacityIn <= 0f)) {
        side = 1f
        separation = capacityOut
    } else if (capacityIn > 0f) {
        side = -1f
        separation = capacityIn
    } else {
        // no zone room to lift either way — keep a tiny natural-side nudge
        val cross = u1.x * u2.y - u1.y * u2.x
        side =
            when {
                abs(d) >= 0.05f * reach -> sign(d)
                abs(cross) >= 0.2f -> sign(cross)
                yBand != null && vertex.y - yBand.start >= yBand.endInclusive - vertex.y -> -1f
                else -> 1f
            }
        separation = 0f
    }
    val n = perp * side

    val t2 = exitOnLeg + n * separation
    val c1 = t1 + entryDir * handle
    val c2 = t2 - u2 * handle
    listOf(t1, c1, c2, t2).forEach { point ->
        if (!point.x.isFinite() || !point.y.isFinite()) return null
    }
    if (yBand != null) {
        listOf(c1, c2, t2).forEach { point ->
            if (point.y > yBand.endInclusive + 0.01f || point.y < yBand.start - 0.01f) return null
        }
    }
    return BuiltRoundingArc(CurlRoundingArc(t1, c1, c2, t2, entryDir, u2), separation)
}

/**
 * All cubic segments of the curl: tangent-continuous rounding arcs for every
 * too-sharp anchor turn, joined by Catmull-Rom runs over the remaining
 * (gentle) anchors. Every segment is (control1, control2, end) and the curve
 * starts at [points].first(), so a Path can consume them directly.
 */
internal fun curlCubics(
    points: List<Offset>,
    yBand: ClosedFloatingPointRange<Float>? = null,
): List<List<Offset>> {
    val merged = mergeShortLegs(points)
    val count = merged.size
    if (count < 2) return emptyList()

    val arcs = arrayOfNulls<CurlRoundingArc>(count)
    for (i in 1 until count - 1) {
        arcs[i] = roundingArc(merged[i - 1], merged[i], merged[i + 1], yBand)
    }
    // pin each arc's entry to the previous arc's exit when two sharp turns are
    // adjacent, so they share a tangent-continuous junction
    for (i in 2 until count - 1) {
        val previous = arcs[i - 1]
        val current = arcs[i]
        if (previous != null && current != null) {
            arcs[i] = roundingArc(merged[i - 1], merged[i], merged[i + 1], yBand, previous)
        }
    }

    val segments = mutableListOf<List<Offset>>()
    var runStart = 0
    for (i in 1 until count) {
        val arc = arcs[i]
        if (arc != null || i == count - 1) {
            val run = merged.subList(runStart, i + 1).toMutableList()
            var entryDir: Offset? = null
            var exitDir: Offset? = null
            if (runStart > 0) {
                val previousArc = arcs[runStart]!!
                run[0] = previousArc.t2
                entryDir = previousArc.exitDir
            }
            if (arc != null) {
                run[run.lastIndex] = arc.t1
                exitDir = arc.entryDir
            }
            // a two-point run whose ends coincide is fully absorbed by the arcs
            if ((run.last() - run.first()).getDistance() > 0.5f || run.size > 2) {
                segments +=
                    catmullRomSegments(run, yBand, entryDir, exitDir)
            }
            if (arc != null) {
                segments += arc.segment()
                runStart = i
            }
        }
    }
    return segments
}

/** Clamped Catmull-Rom spline through the points, as cubic bezier segments,
 * exactly like the Windows `SmoothSpline` (control offsets are ±Δ/6).
 *
 * Two smoothing refinements keep every turn rounded:
 *  1. an anchor's tangent is damped where the neighbouring legs are much
 *     shorter than the chord it spans — the raw Δ/6 overshoots short legs and
 *     renders as hooks and wiggles;
 *  2. when [yClamp] is given, each anchor's tangent offset is scaled by a
 *     single factor so both of its control points stay inside the band.
 *     Scaling the whole offset keeps the two control points around every
 *     shared anchor exactly opposite each other — the spline stays
 *     tangent-continuous (no kinks) — and since a cubic stays within the
 *     convex hull of its four control points, the whole curve stays inside
 *     the band. No hard clip is ever needed and tips are never truncated.
 *
 * [entryDirection]/[exitDirection] (unit) optionally pin the first/last
 * segment tangents to a rounding arc's leg direction so arc↔run junctions are
 * tangent-continuous too.
 */
internal fun catmullRomSegments(
    points: List<Offset>,
    yClamp: ClosedFloatingPointRange<Float>? = null,
    entryDirection: Offset? = null,
    exitDirection: Offset? = null,
): List<List<Offset>> {
    fun p(i: Int): Offset = points[i.coerceIn(0, points.lastIndex)]

    val count = points.size
    if (count < 2) return emptyList()

    // shared tangent offset at every anchor: (p_next - p_prev) / 6
    val offsets =
        Array(count) { j ->
            Offset(
                (p(j + 1).x - p(j - 1).x) / 6f,
                (p(j + 1).y - p(j - 1).y) / 6f,
            )
        }
    // damp interior tangents where the chord spans much longer than the legs
    for (j in 1 until count - 1) {
        val d = offsets[j]
        val chord = p(j + 1) - p(j - 1)
        val chordLength = chord.getDistance()
        if (chordLength < 1e-3f) continue
        val minLeg =
            min(
                (p(j) - p(j - 1)).getDistance(),
                (p(j + 1) - p(j)).getDistance(),
            )
        val damp = min(1f, 2f * minLeg / chordLength)
        offsets[j] = d * damp
    }
    if (entryDirection != null) {
        // an arc junction departs along its own leg direction, which can sit
        // far off the run's chord; twice the Windows offset spreads that
        // departure turn over more length so the junction stays round
        offsets[0] = entryDirection * ((p(1) - p(0)).getDistance() / 3f)
    }
    if (exitDirection != null) {
        offsets[count - 1] = exitDirection * ((p(count - 1) - p(count - 2)).getDistance() / 3f)
    }
    if (yClamp != null) {
        for (j in 0 until count) {
            val d = offsets[j]
            if (abs(d.y) < 1e-4f) continue
            // both control points of this tangent move by ±d scaled together
            val room = min(yClamp.endInclusive - p(j).y, p(j).y - yClamp.start)
            val scale = (room / abs(d.y)).coerceIn(0f, 1f)
            offsets[j] = Offset(d.x * scale, d.y * scale)
        }
    }

    return buildList {
        for (i in 0 until count - 1) {
            add(
                listOf(
                    // control 1
                    p(i) + offsets[i],
                    // control 2
                    p(i + 1) - offsets[i + 1],
                    // end
                    p(i + 1),
                ),
            )
        }
    }
}

/** The curl as a single open path: sharp anchor turns replaced by
 * tangent-continuous rounding arcs, then the clamped spline over the gentle
 * runs. [yBand] constrains every generated point and spline control point to
 * the decorative zone band. */
internal fun curlPath(
    points: List<Offset>,
    yBand: ClosedFloatingPointRange<Float>? = null,
): Path =
    Path().apply {
        moveTo(points.first().x, points.first().y)
        for ((c1, c2, end) in curlCubics(points, yBand)) {
            cubicTo(c1.x, c1.y, c2.x, c2.y, end.x, end.y)
        }
    }

/**
 * Decorative edge curls behind the home content: a connect press rebuilds both
 * curls with a fresh independent random route from their own edge back to that
 * same edge (Windows `RefreshCurls`), drawn out over 700ms (sine ease-in-out,
 * in sync with the orb's spin); a disconnect press retracts the exact pair
 * currently on screen backwards into its edges over the same 700ms. The
 * curls are constrained to a bounded zone behind the orb by their generated
 * geometry — every point and spline control point is kept inside the zone
 * (inset by half the stroke for the round caps), so they never reach the
 * status header or the bottom cards and no hard clipping is applied. Every
 * turn renders rounded: too-sharp anchor turns are replaced by tangent-
 * continuous rounding arcs before the spline, the spline's zone clamp scales
 * whole tangent vectors (never one control point alone, which would kink the
 * curve), uneven-leg tangents are damped against hooks, and the stroke uses
 * round caps and joins. The curvature range spans from nearly straight to
 * pronounced bends, always with at most two gentle bends. An explicit
 * arc-length floor ([CurlMinArcLength]) is enforced on the resolved route
 * after the geometric constraints, so even the gentlest curl renders long
 * enough to read as a curl — grown while staying inside the zone. They are
 * stroke-only at 12% alpha and carry no accessibility semantics. Reduced
 * motion shows them fully drawn, or removes them, instantly.
 */
@Composable
fun EdgeCurls(
    tunnelState: TunnelState,
    generation: Int,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val visible = tunnelState.togglesOff()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(generation, visible, reducedMotion) {
        when {
            // retract backwards from wherever the draw reached — the specs are
            // unchanged since the last connect press, so this reverses the
            // exact curl pair currently on screen
            !visible ->
                if (reducedMotion) {
                    progress.snapTo(0f)
                } else {
                    progress.animateTo(0f, tween(CURL_DURATION_MS, easing = CurlSineEaseInOut))
                }
            // reduced motion: show fully drawn, no animation
            reducedMotion -> progress.snapTo(1f)
            // a connect press rebuilds the curls and restarts the draw from hidden
            else -> {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(CURL_DURATION_MS, easing = CurlSineEaseInOut))
            }
        }
    }

    // a fresh independent roll for each curl on every connect press, like the
    // two RandomCurl calls in Windows' RefreshCurls; unchanged while
    // disconnected/retracting so the same shapes animate back in
    val specs = remember(generation) { listOf(randomCurlSpec(), randomCurlSpec()) }
    val color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)

    Canvas(
        modifier =
            modifier
                .fillMaxSize()
                // decorative only: hidden from accessibility entirely
                .clearAndSetSemantics {}
                .drawWithCache {
                    val stroke = CurlStrokeWidth.toPx()
                    val minBendDepth = CurlMinBendDepth.toPx()
                    // no hard clip: the zone band is inset by half the stroke so the round
                    // caps stay inside, every generated point is clamped to it, the arc
                    // lift is capped by it, and the spline control points are pulled in by
                    // scaling whole tangents — the curve cannot overshoot the zone, so
                    // nothing is ever cut off mid-stroke
                    val yRange = curlZoneRange(size.height, insetPx = stroke / 2f)
                    val minArcLength = CurlMinArcLength.toPx()
                    // Geometry and paths depend only on the canvas size and the
                    // generation specs, so build them once here; the draw block
                    // below only trims each path to the current progress.
                    val leftPath =
                        curlPath(
                            specs[0].points(
                                size.width,
                                size.height,
                                fromLeft = true,
                                minBendDepth,
                                yRange,
                                minArcLength,
                            ),
                            yRange,
                        )
                    val rightPath =
                        curlPath(
                            specs[1].points(
                                size.width,
                                size.height,
                                fromLeft = false,
                                minBendDepth,
                                yRange,
                                minArcLength,
                            ),
                            yRange,
                        )
                    val leftMeasure = PathMeasure().apply { setPath(leftPath, false) }
                    val rightMeasure = PathMeasure().apply { setPath(rightPath, false) }
                    val drawn = Path()
                    onDrawBehind {
                        val p = progress.value
                        if (p <= 0f) return@onDrawBehind
                        drawCurlSegment(leftMeasure, color, stroke, p, drawn)
                        drawCurlSegment(rightMeasure, color, stroke, p, drawn)
                    }
                },
    ) { }
}

/**
 * Draws one curl as the partial path segment from its edge to [progress] of the
 * full curve: progress 0 → 1 draws out from the edge, 1 → 0 retracts back into
 * it. Round caps keep the ends smooth while the segment grows, and round joins
 * keep any stroke overlap smooth.
 */
private fun DrawScope.drawCurlSegment(
    measure: PathMeasure,
    color: Color,
    strokePx: Float,
    progress: Float,
    drawn: Path,
) {
    val length = measure.length
    if (length <= 0f) return
    drawn.reset()
    if (!measure.getSegment(0f, length * progress.coerceIn(0f, 1f), drawn)) return
    drawPath(
        path = drawn,
        color = color,
        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
