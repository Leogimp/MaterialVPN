package com.materialvpn.feature.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Material Design 3 expressive shape library for the connect orb.
 *
 * Every shape is built inside a 100×100 design box (y pointing down) and
 * normalized so its largest dimension is exactly 100; the orb renderer scales
 * each one uniformly about the center, so shapes keep their own aspect ratios
 * like the M3 shape picker. A random (non-repeating) shape is picked on every
 * press and the orb spins + pulses between them.
 *
 * Pure-Kotlin port of the Windows `OrbShapes.cs` library: same 17 entries in
 * the same order with the same display weights, so the two clients feel alike.
 */
sealed interface OrbSegment {
    data class Line(
        val x: Float,
        val y: Float,
    ) : OrbSegment

    data class Quad(
        val controlX: Float,
        val controlY: Float,
        val endX: Float,
        val endY: Float,
    ) : OrbSegment

    data class Cubic(
        val c1x: Float,
        val c1y: Float,
        val c2x: Float,
        val c2y: Float,
        val endX: Float,
        val endY: Float,
    ) : OrbSegment
}

data class OrbShape(
    val startX: Float,
    val startY: Float,
    val segments: List<OrbSegment>,
    val weight: Double,
)

object OrbShapes {
    /** The full shape set, ordered roughly from simplest to spikiest. */
    val all: List<OrbShape> = buildEntries()

    val weights: List<Double>
        get() = all.map(OrbShape::weight)

    /** A random index different from [current] (no repeats). */
    fun nextIndex(current: Int): Int {
        val count = all.size
        if (count <= 1) return 0
        var next = Random.nextInt(count)
        while (next == current) next = Random.nextInt(count)
        return next
    }

    private fun buildEntries(): List<OrbShape> =
        listOf(
            normalized(circle(), 1.00), // Circle
            normalized(roundedRect(24f), 1.00), // Square
            normalized(ellipse(cx = 50f, cy = 50f, rx = 37f, ry = 50f), 1.00), // Oval
            normalized(roundedRect(48f), 1.00), // Pill
            normalized(
                roundedPolygon(
                    12f,
                    Point(50f, 3f),
                    Point(97f, 50f),
                    Point(50f, 97f),
                    Point(3f, 50f),
                ),
                1.00,
            ), // Diamond
            normalized(
                roundedPolygon(
                    12f,
                    Point(26f, 6f),
                    Point(74f, 6f),
                    Point(97f, 50f),
                    Point(74f, 94f),
                    Point(26f, 94f),
                    Point(3f, 50f),
                ),
                1.00,
            ), // Clamshell
            normalized(cookie(lobes = 4, bulge = 0.35, rotationDeg = 45.0), 1.05), // 4-sided cookie
            normalized(cookie(lobes = 6, bulge = 0.30, rotationDeg = 30.0), 1.05), // 6-sided cookie
            normalized(cookie(lobes = 8, bulge = 0.28, rotationDeg = 22.5), 1.05), // Sunny
            normalized(cookie(lobes = 8, bulge = 0.45, rotationDeg = 22.5), 1.08), // Very sunny
            normalized(cookie(lobes = 4, bulge = -0.60, rotationDeg = 45.0), 1.10), // 4-leaf clover
            normalized(cookie(lobes = 8, bulge = -0.35, rotationDeg = 0.0), 1.08), // 8-leaf clover
            normalized(starPolygon(points = 8, innerRatio = 0.55, rounding = 0f), 1.12), // Burst
            normalized(starPolygon(points = 8, innerRatio = 0.62, rounding = 6f), 1.10), // Soft burst
            normalized(starPolygon(points = 10, innerRatio = 0.50, rounding = 4f), 1.10), // Soft boom
            normalized(cookie(lobes = 6, bulge = 0.52, rotationDeg = 0.0), 1.06), // Flower
            normalized(cookie(lobes = 4, bulge = 0.55, rotationDeg = 0.0), 1.06), // Puffy diamond
        )

    // ---------- simple primitives ----------

    private fun circle(): RawShape = ellipse(cx = 50f, cy = 50f, rx = 50f, ry = 50f)

    /** Ellipse approximated with four cubic beziers (the standard kappa form). */
    private fun ellipse(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
    ): RawShape {
        val kx = KAPPA * rx
        val ky = KAPPA * ry
        val top = Point(cx, cy - ry)
        val right = Point(cx + rx, cy)
        val bottom = Point(cx, cy + ry)
        val left = Point(cx - rx, cy)
        return RawShape(
            start = top,
            segments =
                listOf(
                    OrbSegment.Cubic(cx + kx, cy - ry, cx + rx, cy - ky, right.x, right.y),
                    OrbSegment.Cubic(cx + rx, cy + ky, cx + kx, cy + ry, bottom.x, bottom.y),
                    OrbSegment.Cubic(cx - kx, cy + ry, cx - rx, cy + ky, left.x, left.y),
                    OrbSegment.Cubic(cx - rx, cy - ky, cx - kx, cy - ry, top.x, top.y),
                ),
        )
    }

    private fun roundedRect(radius: Float): RawShape {
        val left = 2f
        val top = 2f
        val right = 98f
        val bottom = 98f
        val r = min(radius, (right - left) / 2f)
        val k = KAPPA * r
        return RawShape(
            start = Point(left + r, top),
            segments =
                listOf(
                    OrbSegment.Line(right - r, top),
                    OrbSegment.Cubic(right - r + k, top, right, top + r - k, right, top + r),
                    OrbSegment.Line(right, bottom - r),
                    OrbSegment.Cubic(right, bottom - r + k, right - r + k, bottom, right - r, bottom),
                    OrbSegment.Line(left + r, bottom),
                    OrbSegment.Cubic(left + r - k, bottom, left, bottom - r + k, left, bottom - r),
                    OrbSegment.Line(left, top + r),
                    OrbSegment.Cubic(left, top + r - k, left + r - k, top, left + r, top),
                ),
        )
    }

    // ---------- parametric families ----------

    private data class Point(
        val x: Float,
        val y: Float,
    )

    private data class RawShape(
        val start: Point,
        val segments: List<OrbSegment>,
    )

    /** Rounded polygon: quadratic rounding at every corner. */
    private fun roundedPolygon(
        radius: Float,
        vararg pts: Point,
    ): RawShape {
        val n = pts.size

        fun at(i: Int): Point = pts[(i + n) % n]

        // per-corner rounding, clamped to half the shorter adjacent edge
        val entries = arrayOfNulls<Point>(n)
        val exits = arrayOfNulls<Point>(n)
        for (i in 0 until n) {
            val p = at(i)
            val prev = at(i - 1)
            val next = at(i + 1)
            val lenPrev = dist(p, prev)
            val lenNext = dist(p, next)
            val r = min(radius, min(lenPrev, lenNext) / 2f)
            entries[i] = lerp(p, prev, r / lenPrev)
            exits[i] = lerp(p, next, r / lenNext)
        }

        val segments = mutableListOf<OrbSegment>()
        for (i in 1 until n) {
            segments += OrbSegment.Line(entries[i]!!.x, entries[i]!!.y)
            segments += OrbSegment.Quad(at(i).x, at(i).y, exits[i]!!.x, exits[i]!!.y)
        }
        segments += OrbSegment.Line(entries[0]!!.x, entries[0]!!.y)
        segments += OrbSegment.Quad(at(0).x, at(0).y, exits[0]!!.x, exits[0]!!.y)
        return RawShape(start = exits[0]!!, segments = segments)
    }

    /**
     * n-lobed cookie/clover/flower: vertices on a circle, each edge replaced by a
     * quadratic bezier whose control sits at radius * (1 + bulge). Positive bulge
     * puffs the edges outward (cookies, flower), negative pulls them in (clovers).
     * Vertices are rounded so the lobes stay smooth through the morph.
     */
    private fun cookie(
        lobes: Int,
        bulge: Double,
        rotationDeg: Double,
    ): RawShape {
        val r = 44.0
        val rounding = 6f

        fun vertex(k: Double): Point {
            val a = (rotationDeg - 90.0 + k * 360.0 / lobes) * PI / 180.0
            return point(50.0 + r * cos(a), 50.0 + r * sin(a))
        }

        fun edgeControl(k: Double): Point {
            val mid = (rotationDeg - 90.0 + (k + 0.5) * 360.0 / lobes) * PI / 180.0
            return point(50.0 + r * (1 + bulge) * cos(mid), 50.0 + r * (1 + bulge) * sin(mid))
        }

        fun entry(k: Double): Point = offset(vertex(k), edgeControl(k - 1), rounding)

        fun exit(k: Double): Point = offset(vertex(k), edgeControl(k), rounding)

        val segments = mutableListOf<OrbSegment>()
        for (k in 0 until lobes) {
            val kd = k.toDouble()
            // bulged edge, cut short at the rounded corner
            val ec = edgeControl(kd)
            val en = entry(kd + 1)
            segments += OrbSegment.Quad(ec.x, ec.y, en.x, en.y)
            // rounded corner at the vertex
            val v = vertex(kd + 1)
            val ex = exit(kd + 1)
            segments += OrbSegment.Quad(v.x, v.y, ex.x, ex.y)
        }
        val start = exit(0.0)
        return RawShape(start = start, segments = segments)
    }

    /** n-pointed star (burst / boom); a small rounding softens the points. */
    private fun starPolygon(
        points: Int,
        innerRatio: Double,
        rounding: Float,
    ): RawShape {
        val rOuter = 46f
        val rInner = 46f * innerRatio.toFloat()
        val pts = arrayOfNulls<Point>(points * 2)
        for (k in 0 until points * 2) {
            val r = if (k % 2 == 0) rOuter else rInner
            val a = (-90.0 + k * 180.0 / points) * PI / 180.0
            pts[k] = point(50.0 + r * cos(a), 50.0 + r * sin(a))
        }
        return roundedPolygon(rounding, *pts.requireNoNulls())
    }

    // ---------- normalization ----------

    /**
     * Scale/center the raw shape so its largest dimension is exactly 100 and the
     * outline is centered inside the 100×100 design box (matching the Windows
     * `Norm` transform, but baked into the coordinates).
     */
    private fun normalized(
        raw: RawShape,
        weight: Double,
    ): OrbShape {
        val bounds = boundsOf(raw.start.x, raw.start.y, raw.segments)
        val width = bounds[2] - bounds[0]
        val height = bounds[3] - bounds[1]
        if (width <= 0f || height <= 0f) {
            return OrbShape(raw.start.x, raw.start.y, raw.segments, weight)
        }
        val s = (100f / max(width, height)).toDouble()
        val centerX = (bounds[0] + bounds[2]) / 2f
        val centerY = (bounds[1] + bounds[3]) / 2f

        fun map(
            x: Float,
            y: Float,
        ): Pair<Float, Float> = (((x - centerX) * s) + 50f).toFloat() to (((y - centerY) * s) + 50f).toFloat()

        val start = map(raw.start.x, raw.start.y)
        val segments =
            raw.segments.map { segment ->
                when (segment) {
                    is OrbSegment.Line ->
                        map(segment.x, segment.y).let { OrbSegment.Line(it.first, it.second) }
                    is OrbSegment.Quad ->
                        map(segment.controlX, segment.controlY).let { c ->
                            map(segment.endX, segment.endY).let { e ->
                                OrbSegment.Quad(c.first, c.second, e.first, e.second)
                            }
                        }
                    is OrbSegment.Cubic ->
                        map(segment.c1x, segment.c1y).let { c1 ->
                            map(segment.c2x, segment.c2y).let { c2 ->
                                map(segment.endX, segment.endY).let { e ->
                                    OrbSegment.Cubic(c1.first, c1.second, c2.first, c2.second, e.first, e.second)
                                }
                            }
                        }
                }
            }
        return OrbShape(start.first, start.second, segments, weight)
    }

    /** Axis-aligned bounds of a shape, sampled along every bezier. */
    internal fun boundsOf(shape: OrbShape): FloatArray = boundsOf(shape.startX, shape.startY, shape.segments)

    private fun boundsOf(
        startX: Float,
        startY: Float,
        segments: List<OrbSegment>,
    ): FloatArray {
        var minX = startX
        var maxX = startX
        var minY = startY
        var maxY = startY

        fun take(
            x: Float,
            y: Float,
        ) {
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }

        take(startX, startY)
        var currentX = startX
        var currentY = startY
        for (segment in segments) {
            when (segment) {
                is OrbSegment.Line -> take(segment.x, segment.y)
                is OrbSegment.Quad -> {
                    for (i in 1..BOUNDS_SAMPLES) {
                        val t = i.toFloat() / BOUNDS_SAMPLES
                        val mt = 1f - t
                        take(
                            mt * mt * currentX + 2f * mt * t * segment.controlX + t * t * segment.endX,
                            mt * mt * currentY + 2f * mt * t * segment.controlY + t * t * segment.endY,
                        )
                    }
                }
                is OrbSegment.Cubic -> {
                    for (i in 1..BOUNDS_SAMPLES) {
                        val t = i.toFloat() / BOUNDS_SAMPLES
                        val mt = 1f - t
                        take(
                            mt * mt * mt * currentX +
                                3f * mt * mt * t * segment.c1x +
                                3f * mt * t * t * segment.c2x +
                                t * t * t * segment.endX,
                            mt * mt * mt * currentY +
                                3f * mt * mt * t * segment.c1y +
                                3f * mt * t * t * segment.c2y +
                                t * t * t * segment.endY,
                        )
                    }
                }
            }
            currentX = segment.endX()
            currentY = segment.endY()
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    private fun OrbSegment.endX(): Float =
        when (this) {
            is OrbSegment.Line -> x
            is OrbSegment.Quad -> endX
            is OrbSegment.Cubic -> endX
        }

    private fun OrbSegment.endY(): Float =
        when (this) {
            is OrbSegment.Line -> y
            is OrbSegment.Quad -> endY
            is OrbSegment.Cubic -> endY
        }

    // ---------- helpers ----------

    private fun dist(
        a: Point,
        b: Point,
    ): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun lerp(
        a: Point,
        b: Point,
        t: Float,
    ): Point = Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    /** Point `d` units from `p` in the direction of `toward`. */
    private fun offset(
        p: Point,
        toward: Point,
        d: Float,
    ): Point {
        val len = dist(p, toward)
        return if (len < 1e-9f) p else lerp(p, toward, d / len)
    }

    private fun point(
        x: Double,
        y: Double,
    ): Point = Point(x.toFloat(), y.toFloat())

    private const val KAPPA = 0.5522847498f
    private const val BOUNDS_SAMPLES = 24
}
