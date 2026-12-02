package com.materialvpn.feature.home

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.min
import kotlin.random.Random

class EdgeCurlsTest {
    private val width = 800f
    private val height = 1200f

    @Test
    fun durationMatchesWindowsCurlAnimation() {
        assertEquals(700, CURL_DURATION_MS)
    }

    @Test
    fun sineEaseInOutMatchesWindowsSineEase() {
        // rest at both ends, peak speed at the center (WPF SineEase EaseInOut)
        assertEquals(0f, CurlSineEaseInOut.transform(0f), 1e-6f)
        assertEquals(0.5f, CurlSineEaseInOut.transform(0.5f), 1e-6f)
        assertEquals(1f, CurlSineEaseInOut.transform(1f), 1e-6f)
        assertEquals(0.1464f, CurlSineEaseInOut.transform(0.25f), 1e-3f)
        assertEquals(0.8536f, CurlSineEaseInOut.transform(0.75f), 1e-3f)
    }

    @Test
    fun specRangesMatchConstrainedCurlZone() {
        val random = Random(42)
        repeat(200) {
            val spec = randomCurlSpec(random)
            assertTrue(spec.maxDepthFraction in 0.14f..0.46f)
            assertTrue(spec.startYFraction in 0.24f..0.44f)
            assertTrue(spec.endYFraction in 0.40f..0.58f)
            assertTrue("1-2 bends", spec.bends.size in 1..2)
            spec.bends.forEach { bend ->
                assertTrue(bend.depthFactor in 0.55f..1.00f)
                assertTrue(bend.yStep in -0.20f..0.20f)
            }
        }
    }

    @Test
    fun curvatureRangeSpansGentleToPronounced() {
        // the widened range must allow both nearly-flat and pronounced curls
        val random = Random(9)
        val depths = (0..100).map { randomCurlSpec(random).maxDepthFraction * width }
        assertTrue("gentle curls exist", depths.any { it < 0.20f * width })
        assertTrue("pronounced curls exist", depths.any { it > 0.38f * width })
    }

    @Test
    fun zoneRangeInsetsByHalfTheStroke() {
        val plain = curlZoneRange(height)
        assertEquals(CURL_ZONE_TOP_FRACTION * height, plain.start, 0.01f)
        assertEquals(CURL_ZONE_BOTTOM_FRACTION * height, plain.endInclusive, 0.01f)

        val inset = curlZoneRange(height, insetPx = 20f)
        assertEquals(CURL_ZONE_TOP_FRACTION * height + 20f, inset.start, 0.01f)
        assertEquals(CURL_ZONE_BOTTOM_FRACTION * height - 20f, inset.endInclusive, 0.01f)
    }

    @Test
    fun sameSeedProducesSameSpec() {
        assertEquals(randomCurlSpec(Random(7)), randomCurlSpec(Random(7)))
        assertNotEquals(randomCurlSpec(Random(7)), randomCurlSpec(Random(8)))
    }

    @Test
    fun endpointsSitOnTheirOwnEdge() {
        val left = randomCurlSpec(Random(1)).points(width, height, fromLeft = true)
        assertEquals(0f, left.first().x, 0.01f)
        assertEquals(0f, left.last().x, 0.01f)

        val right = randomCurlSpec(Random(1)).points(width, height, fromLeft = false)
        assertEquals(width, right.first().x, 0.01f)
        assertEquals(width, right.last().x, 0.01f)
    }

    @Test
    fun endpointYFractionsAreHonoredInsideTheZone() {
        val spec =
            CurlSpec(
                maxDepthFraction = 0.30f,
                startYFraction = 0.26f,
                endYFraction = 0.56f,
                swapEnds = false,
                bends = listOf(CurlBend(1f, 0f), CurlBend(1f, 0f)),
            )
        val points = spec.points(width, height, fromLeft = true)
        assertEquals(0.26f * height, points.first().y, 0.01f)
        assertEquals(0.56f * height, points.last().y, 0.01f)
    }

    @Test
    fun endpointFractionsOutsideTheZoneAreClampedIn() {
        val spec =
            CurlSpec(
                maxDepthFraction = 0.30f,
                startYFraction = 0.05f,
                endYFraction = 0.95f,
                swapEnds = false,
                bends = emptyList(),
            )
        val points = spec.points(width, height, fromLeft = true)
        assertEquals(CURL_ZONE_TOP_FRACTION * height, points.first().y, 0.01f)
        assertEquals(CURL_ZONE_BOTTOM_FRACTION * height, points.last().y, 0.01f)
    }

    @Test
    fun swappedEndsReverseTheEndpoints() {
        val unswapped =
            CurlSpec(0.3f, 0.2f, 0.8f, swapEnds = false, bends = listOf(CurlBend(1f, 0f)))
        val swapped =
            CurlSpec(0.3f, 0.2f, 0.8f, swapEnds = true, bends = listOf(CurlBend(1f, 0f)))
        val a = unswapped.points(width, height, fromLeft = true)
        val b = swapped.points(width, height, fromLeft = true)
        assertEquals(a.first().y, b.last().y, 0.01f)
        assertEquals(a.last().y, b.first().y, 0.01f)
    }

    @Test
    fun bendDepthFollowsSineArcWithFloor() {
        // depth = max(30dp, sin(t·π) · maxDepth · depthFactor), like Windows
        val maxDepth = 0.5f * width
        val spec =
            CurlSpec(
                maxDepthFraction = 0.5f,
                startYFraction = 0.5f,
                endYFraction = 0.5f,
                swapEnds = false,
                bends = listOf(CurlBend(1f, 0f), CurlBend(1f, 0f), CurlBend(1f, 0f)),
            )
        val points = spec.points(width, height, fromLeft = true, minBendDepthPx = 0f)
        val expected = listOf(0.7071f, 1f, 0.7071f).map { it * maxDepth }
        points.slice(1..3).forEachIndexed { i, point ->
            assertEquals(expected[i], point.x, 0.5f)
            assertEquals(0.5f * height, point.y, 0.01f)
        }

        // a depth factor that collapses the sine arc falls back to the floor
        val floored = spec.copy(bends = listOf(CurlBend(0.01f, 0f), CurlBend(1f, 0f)))
        val flooredPoints = floored.points(width, height, fromLeft = true, minBendDepthPx = 30f)
        assertEquals(30f, flooredPoints[1].x, 0.01f)
    }

    @Test
    fun verticalWalkIsClampedToDecorativeZone() {
        val random = Random(3)
        repeat(200) {
            val spec = randomCurlSpec(random)
            val points = spec.points(width, height, fromLeft = true)
            points.forEach { point ->
                assertTrue(point.y in CURL_ZONE_TOP_FRACTION * height..CURL_ZONE_BOTTOM_FRACTION * height)
            }
        }
    }

    @Test
    fun walkClampKeepsBendsOffTheZoneEdge() {
        // bend anchors clamp into the band shrunk by a margin, so a clamped
        // tangent never collapses to zero exactly at the band edge (which
        // rendered as a flat kink)
        val spec =
            CurlSpec(
                maxDepthFraction = 0.3f,
                startYFraction = 0.05f,
                endYFraction = 0.95f,
                swapEnds = false,
                bends = listOf(CurlBend(1f, -0.4f)),
            )
        val band = curlZoneRange(height)
        val margin = (band.endInclusive - band.start) * CURL_ZONE_MARGIN_FRACTION
        val points = spec.points(width, height, fromLeft = true)
        assertTrue(points[1].y >= band.start + margin - 0.01f)
        assertTrue(points[1].y <= band.endInclusive - margin + 0.01f)
        // endpoints still clamp to the plain band
        assertEquals(band.start, points.first().y, 0.01f)
        assertEquals(band.endInclusive, points.last().y, 0.01f)
    }

    @Test
    fun bothCurlsStayInsideTheDecorativeZoneOnBothEdges() {
        val random = Random(11)
        repeat(200) {
            val left = randomCurlSpec(random).points(width, height, fromLeft = true)
            val right = randomCurlSpec(random).points(width, height, fromLeft = false)
            (left + right).forEach { point ->
                assertTrue(point.y >= CURL_ZONE_TOP_FRACTION * height)
                assertTrue(point.y <= CURL_ZONE_BOTTOM_FRACTION * height)
                // shallow reach: never sweeps across the screen, even when the
                // arc-length floor has grown the bends to the depth cap
                assertTrue(
                    point.x in 0f..CURL_MAX_DEPTH_FRACTION * width + 0.01f ||
                        point.x in width - CURL_MAX_DEPTH_FRACTION * width - 0.01f..width,
                )
            }
        }
    }

    @Test
    fun insetZoneKeepsPointsAndStrokeInsideWithoutClipping() {
        val random = Random(21)
        // half of a 15dp stroke, as the composable passes it
        val halfStroke = CurlStrokeWidth.value / 2f
        val insetRange = curlZoneRange(height, insetPx = halfStroke)
        repeat(200) {
            val points = randomCurlSpec(random).points(width, height, fromLeft = true, yRange = insetRange)
            points.forEach { point ->
                assertTrue(point.y >= insetRange.start - 0.01f)
                assertTrue(point.y <= insetRange.endInclusive + 0.01f)
            }
            // and the clamped spline never leaves the zone either
            catmullRomSegments(points, insetRange).forEach { segment ->
                segment.forEach { control ->
                    assertTrue(control.y >= insetRange.start - 0.01f)
                    assertTrue(control.y <= insetRange.endInclusive + 0.01f)
                }
            }
        }
    }

    @Test
    fun rightCurlMirrorsLeftCoordinates() {
        val spec = randomCurlSpec(Random(5))
        val left = spec.points(width, height, fromLeft = true)
        val right = spec.points(width, height, fromLeft = false)
        assertEquals(left.size, right.size)
        left.forEachIndexed { i, point ->
            assertEquals(width - point.x, right[i].x, 0.01f)
            assertEquals(point.y, right[i].y, 0.01f)
        }
    }

    @Test
    fun catmullRomProducesOneBezierPerSpan() {
        val points =
            listOf(
                Offset(0f, 0f),
                Offset(100f, 50f),
                Offset(0f, 100f),
            )
        val segments = catmullRomSegments(points)
        assertEquals(2, segments.size)
        assertEquals(points[1], segments[0][2])
        assertEquals(points[2], segments[1][2])
    }

    @Test
    fun catmullRomEndsAreClampedToThePointList() {
        // with clamped ends, the first control point is p0 + (p1 - p0) / 6,
        // exactly like the Windows SmoothSpline tangent offsets
        val points = listOf(Offset(0f, 0f), Offset(60f, 60f))
        val segments = catmullRomSegments(points)
        assertEquals(1, segments.size)
        val (c1, c2, end) = segments[0]
        assertEquals(Offset(10f, 10f), c1)
        assertEquals(Offset(50f, 50f), c2)
        assertEquals(points[1], end)
    }

    @Test
    fun catmullRomKeepsTextbookOffsetsOnEvenLegs() {
        // evenly spaced collinear anchors keep the raw ±Δ/6 offsets
        val points =
            listOf(
                Offset(0f, 0f),
                Offset(100f, 0f),
                Offset(200f, 0f),
                Offset(300f, 0f),
            )
        val segments = catmullRomSegments(points)
        assertEquals(Offset(400f / 3f, 0f), segments[1][0])
        assertEquals(Offset(500f / 3f, 0f), segments[1][1])
    }

    @Test
    fun catmullRomDampsTangentsOnUnevenLegs() {
        // a tangent spanning much longer than its neighbouring legs overshoots
        // them and rendered as hooks; it is scaled down to the local leg scale
        val points = listOf(Offset(0f, 0f), Offset(0f, 300f), Offset(400f, 600f))
        val segments = catmullRomSegments(points)
        val chord = Offset(400f, 600f)
        val damp = min(1f, 2f * 300f / chord.getDistance())
        val expected = Offset(0f, 300f) + chord * (damp / 6f)
        val (c1, _, _) = segments[1]
        assertEquals(expected.x, c1.x, 0.01f)
        assertEquals(expected.y, c1.y, 0.01f)
    }

    @Test
    fun clampedSplineKeepsControlPointsInTheBand() {
        // big y jumps between in-band anchors throw the raw control points far
        // outside; the tangent scaling pulls every control point back inside
        val points =
            listOf(
                Offset(0f, 500f),
                Offset(300f, 290f),
                Offset(0f, 700f),
                Offset(120f, 400f),
            )
        val band = 264f..720f
        val clamped = catmullRomSegments(points, band)
        clamped.flatten().forEach { control ->
            assertTrue(control.y >= band.start - 0.01f)
            assertTrue(control.y <= band.endInclusive + 0.01f)
        }
        // end points pass through untouched
        assertEquals(points[1], clamped[0][2])
        assertEquals(points[2], clamped[1][2])
        assertEquals(points[3], clamped[2][2])
    }

    @Test
    fun clampedSplineStaysTangentContinuousAtEveryAnchor() {
        // scaling whole tangent vectors (never clamping one control point
        // alone) keeps the two control points around each shared anchor exactly
        // opposite — the old independent per-control clamp broke that
        // collinearity and rendered as hard angular kinks
        val random = Random(31)
        repeat(200) {
            val points =
                List(4) { index ->
                    Offset(
                        x = if (index == 0 || index == 3) 0f else 0.35f * width,
                        y = (264f + random.nextFloat() * 456f),
                    )
                }
            val band = curlZoneRange(height)
            catmullRomSegments(points, band).zipWithNext { a, b ->
                val anchor = a[2]
                val incoming = anchor - a[1]
                val outgoing = b[0] - anchor
                assertTrue(
                    "cross-tangent ${incoming.getDistance()}x${outgoing.getDistance()}",
                    abs(incoming.x * outgoing.y - incoming.y * outgoing.x) <
                        1e-3f * incoming.getDistance() * outgoing.getDistance(),
                )
            }
        }
    }

    @Test
    fun shortWalkBetweenEqualBendsMergesIntoOneBend() {
        // two bends at the same depth with only a small walk between them read
        // as one bend; keeping both left a tight hook at the walk-around
        val points =
            listOf(
                Offset(0f, 400f),
                Offset(263f, 520f),
                Offset(263f, 480f),
                Offset(0f, 550f),
            )
        assertEquals(3, mergeShortLegs(points).size)
    }

    @Test
    fun distinctBendsAreNotMerged() {
        val points =
            listOf(
                Offset(0f, 400f),
                Offset(150f, 500f),
                Offset(263f, 380f),
                Offset(0f, 550f),
            )
        assertEquals(points.size, mergeShortLegs(points).size)
    }

    @Test
    fun sharpReversalIsRoundedIntoASmoothArc() {
        // an out-and-back bend with no vertical walk — the worst case, which
        // the old spline drew as a sharp angular V — must become a rounded
        // turn while keeping the bend's depth
        val points = listOf(Offset(0f, 600f), Offset(300f, 600f), Offset(0f, 600f))
        val band = curlZoneRange(height)
        val polyline = renderedPolyline(points, band)
        val turn = maxTurnDegrees(polyline)
        assertTrue("max turn $turn", turn < 45f)
        val radius = minCurvatureRadiusPx(polyline)
        assertTrue("min radius $radius", radius > 12f)
        // depth preserved: the arc still sweeps out to the bend
        assertTrue(polyline.maxOf { it.x } > 0.8f * 300f)
        polyline.forEach { point -> assertTrue(point.y in band) }
    }

    @Test
    fun pronouncedBendWithSmallWalkIsRounded() {
        // deep sweep with almost no vertical progress: the old rendering
        // collapsed into a needle; it must round into a smooth hook
        val points = listOf(Offset(0f, 500f), Offset(300f, 515f), Offset(0f, 530f))
        val band = curlZoneRange(height)
        val polyline = renderedPolyline(points, band)
        val turn = maxTurnDegrees(polyline)
        assertTrue("max turn $turn", turn < 45f)
        assertTrue(minCurvatureRadiusPx(polyline) > 10f)
        assertTrue(polyline.maxOf { it.x } > 0.75f * 300f)
        polyline.forEach { point -> assertTrue(point.y in band) }
    }

    @Test
    fun walkAroundBendsRenderWithoutTightHooks() {
        // two equal-depth bends with a modest walk used to leave a tight hook
        // at the walk-around; merging plus rounding must smooth it
        val points =
            listOf(
                Offset(0f, 400f),
                Offset(263f, 520f),
                Offset(263f, 460f),
                Offset(0f, 550f),
            )
        val band = curlZoneRange(height)
        val polyline = renderedPolyline(points, band)
        val turn = maxTurnDegrees(polyline)
        assertTrue("max turn $turn", turn < 45f)
        polyline.forEach { point -> assertTrue(point.y in band) }
    }

    @Test
    fun curveStartsAndEndsAtTheAnchors() {
        val random = Random(13)
        val band = curlZoneRange(height)
        repeat(100) {
            val anchors = randomCurlSpec(random).points(width, height, fromLeft = true, yRange = band)
            val polyline = renderedPolyline(anchors, band)
            assertEquals(anchors.first(), polyline.first())
            assertEquals(anchors.last(), polyline.last())
        }
    }

    @Test
    fun everySegmentJunctionIsTangentContinuous() {
        // arcs and spline runs must join smoothly: at every cubic boundary the
        // exit tangent direction of one segment and the entry tangent direction
        // of the next are collinear — this is what removes the hard corners
        val random = Random(19)
        val band = curlZoneRange(height)
        repeat(200) { index ->
            val anchors = randomCurlSpec(random).points(width, height, fromLeft = true, yRange = band)
            val segments = curlCubics(anchors, band)
            segments.zipWithNext { a, b ->
                val anchor = a[2]
                val incoming = anchor - a[1]
                val outgoing = b[0] - anchor
                assertTrue(
                    "spec $index junction ${incoming.getDistance()}x${outgoing.getDistance()}",
                    abs(incoming.x * outgoing.y - incoming.y * outgoing.x) <
                        1e-3f * incoming.getDistance() * outgoing.getDistance(),
                )
            }
        }
    }

    @Test
    fun randomSpecsRenderSmoothlyInsideTheZone() {
        val random = Random(23)
        val band = curlZoneRange(height, insetPx = CurlStrokeWidth.value / 2f)
        repeat(200) { index ->
            listOf(true, false).forEach { fromLeft ->
                val anchors =
                    randomCurlSpec(random).points(width, height, fromLeft, yRange = band)
                val polyline = renderedPolyline(anchors, band)
                val turn = maxTurnDegrees(polyline)
                assertTrue("spec $index fromLeft $fromLeft turn $turn", turn < 45f)
                polyline.forEach { point ->
                    assertTrue(point.y >= band.start - 0.01f)
                    assertTrue(point.y <= band.endInclusive + 0.01f)
                }
            }
        }
    }

    @Test
    fun everyCurlMeetsTheMinimumRenderedArcLength() {
        // the explicit bottom limit: even a nearly straight, floored-depth
        // route must render at least [CurlMinArcLength] long — measured on the
        // actual rendered curve, not just the anchors
        val random = Random(77)
        val halfStroke = CurlStrokeWidth.value / 2f
        val band = curlZoneRange(height, insetPx = halfStroke)
        val minArcLengthPx = 0.5f * width
        repeat(200) { index ->
            listOf(true, false).forEach { fromLeft ->
                val anchors =
                    randomCurlSpec(random).points(
                        width,
                        height,
                        fromLeft,
                        minBendDepthPx = CurlMinBendDepth.value,
                        yRange = band,
                        minArcLengthPx = minArcLengthPx,
                    )
                val rendered = renderedPolyline(anchors, band)
                val length = polylineLength(rendered)
                assertTrue("spec $index fromLeft $fromLeft length $length", length >= minArcLengthPx)
            }
        }
    }

    @Test
    fun minimumArcLengthHoldsAcrossCanvasSizes() {
        // the floor is a bottom limit, not a fixed-size target: it must hold
        // on small phones and tablets alike, always after the zone clamping
        val random = Random(5)
        listOf(360f to 640f, 411f to 891f, 800f to 1200f, 1080f to 2100f).forEach { (canvasWidth, canvasHeight) ->
            val band = curlZoneRange(canvasHeight, insetPx = CurlStrokeWidth.value / 2f)
            val minArcLengthPx = 0.45f * canvasWidth
            repeat(100) { index ->
                val anchors =
                    randomCurlSpec(random).points(
                        canvasWidth,
                        canvasHeight,
                        fromLeft = true,
                        yRange = band,
                        minArcLengthPx = minArcLengthPx,
                    )
                val rendered = renderedPolyline(anchors, band)
                assertTrue(
                    "${canvasWidth}x$canvasHeight spec $index length ${polylineLength(rendered)}",
                    polylineLength(rendered) >= minArcLengthPx,
                )
            }
        }
    }

    @Test
    fun enforcedCurlsStayInsideTheZoneAndStaySmooth() {
        // growing a short curl to the floor must not push it out of the
        // decorative zone or reintroduce sharp turns
        val random = Random(3)
        val halfStroke = CurlStrokeWidth.value / 2f
        val band = curlZoneRange(height, insetPx = halfStroke)
        repeat(200) { index ->
            val anchors =
                randomCurlSpec(random).points(
                    width,
                    height,
                    fromLeft = true,
                    minBendDepthPx = CurlMinBendDepth.value,
                    yRange = band,
                    minArcLengthPx = 0.5f * width,
                )
            val polyline = renderedPolyline(anchors, band)
            polyline.forEach { point ->
                assertTrue("spec $index y ${point.y}", point.y >= band.start - 0.01f)
                assertTrue("spec $index y ${point.y}", point.y <= band.endInclusive + 0.01f)
            }
            val turn = maxTurnDegrees(polyline)
            assertTrue("spec $index turn $turn", turn < 45f)
            // anti-needle guard: curvature stays finite and rounded — the
            // per-step turn bound above is the smoothness criterion, this
            // only rules out collapsed retraced folds
            assertTrue(
                "spec $index radius ${minCurvatureRadiusPx(polyline)}",
                minCurvatureRadiusPx(polyline) > 3f,
            )
        }
    }

    @Test
    fun endpointsAndEdgeAnchorsAreNotMovedByEnforcement() {
        // the floor grows bends only: both edge endpoints — the curl's own
        // anchor points — keep their exact resolved positions
        val spec =
            CurlSpec(
                maxDepthFraction = 0.14f,
                startYFraction = 0.30f,
                endYFraction = 0.32f,
                swapEnds = false,
                bends = listOf(CurlBend(0.55f, 0f)),
            )
        val band = curlZoneRange(height)
        val before = spec.points(width, height, fromLeft = true, yRange = band)
        val after =
            spec.points(
                width,
                height,
                fromLeft = true,
                yRange = band,
                minArcLengthPx = 0.5f * width,
            )
        assertEquals(before.first(), after.first())
        assertEquals(before.last(), after.last())
        assertTrue(polylineLength(after) >= 0.5f * width)
    }

    /** The actual rendered curve: all cubics flattened to a dense polyline. */
    private fun renderedPolyline(
        anchors: List<Offset>,
        band: ClosedFloatingPointRange<Float>,
    ): List<Offset> {
        val segments = curlCubics(anchors, band)
        if (segments.isEmpty()) return anchors
        val polyline = mutableListOf(anchors.first())
        segments.forEach { segment ->
            val start = polyline.last()
            polyline += flattenCubic(start, segment[0], segment[1], segment[2])
        }
        return polyline
    }

    private fun flattenCubic(
        p0: Offset,
        c1: Offset,
        c2: Offset,
        p3: Offset,
        steps: Int = 24,
    ): List<Offset> =
        (1..steps).map { k ->
            val t = k / steps.toFloat()
            val om = 1f - t
            p0 * (om * om * om) +
                c1 * (3f * t * om * om) +
                c2 * (3f * t * t * om) +
                p3 * (t * t * t)
        }

    /** Largest direction change (degrees) between consecutive segments. */
    private fun maxTurnDegrees(polyline: List<Offset>): Float {
        var maxTurn = 0f
        var last: Offset? = null
        for (i in 1 until polyline.size) {
            val d = polyline[i] - polyline[i - 1]
            if (d.getDistance() < 1e-3f) continue
            val u = d / d.getDistance()
            last?.let { previous ->
                val dot = (previous.x * u.x + previous.y * u.y).coerceIn(-1f, 1f)
                maxTurn = maxOf(maxTurn, Math.toDegrees(acos(dot).toDouble()).toFloat())
            }
            last = u
        }
        return maxTurn
    }

    /** Smallest circumradius over consecutive point triples; huge on straights. */
    private fun minCurvatureRadiusPx(polyline: List<Offset>): Float {
        var minRadius = Float.MAX_VALUE
        for (i in 2 until polyline.size) {
            val a = polyline[i - 2]
            val b = polyline[i - 1]
            val c = polyline[i]
            val ab = b - a
            val bc = c - b
            val abLen = ab.getDistance()
            val bcLen = bc.getDistance()
            if (abLen < 1e-3f || bcLen < 1e-3f) continue
            val cross = abs(ab.x * bc.y - ab.y * bc.x)
            if (cross < 1e-4f) continue
            val radius = abLen * bcLen * (c - a).getDistance() / (2f * cross)
            minRadius = minOf(minRadius, radius)
        }
        return minRadius
    }
}
