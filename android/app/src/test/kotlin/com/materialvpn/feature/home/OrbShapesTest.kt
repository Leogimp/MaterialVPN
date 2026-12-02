package com.materialvpn.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbShapesTest {
    @Test
    fun shapeLibraryHas17Shapes() {
        assertEquals(17, OrbShapes.all.size)
        assertEquals(17, OrbShapes.weights.size)
    }

    @Test
    fun weightsMatchWindowsLibrary() {
        // the per-shape display weights ported 1:1 from OrbShapes.cs
        val expected =
            listOf(
                1.00, // Circle
                1.00, // Square
                1.00, // Oval
                1.00, // Pill
                1.00, // Diamond
                1.00, // Clamshell
                1.05, // 4-sided cookie
                1.05, // 6-sided cookie
                1.05, // Sunny
                1.08, // Very sunny
                1.10, // 4-leaf clover
                1.08, // 8-leaf clover
                1.12, // Burst
                1.10, // Soft burst
                1.10, // Soft boom
                1.06, // Flower
                1.06, // Puffy diamond
            )
        assertEquals(expected, OrbShapes.weights)
    }

    @Test
    fun nextIndexNeverRepeatsCurrent() {
        repeat(100) { current ->
            val next = OrbShapes.nextIndex(current % OrbShapes.all.size)
            assertNotEquals(current % OrbShapes.all.size, next)
            assertTrue(next in OrbShapes.all.indices)
        }
    }

    @Test
    fun shapesAreNormalizedTo100() {
        for (shape in OrbShapes.all) {
            val bounds = OrbShapes.boundsOf(shape)
            val width = bounds[2] - bounds[0]
            val height = bounds[3] - bounds[1]
            val largest = maxOf(width, height)
            assertEquals("shape largest dimension", 100f, largest, 0.5f)
            assertEquals("shape centered horizontally", 50f, (bounds[0] + bounds[2]) / 2f, 0.5f)
            assertEquals("shape centered vertically", 50f, (bounds[1] + bounds[3]) / 2f, 0.5f)
        }
    }
}
