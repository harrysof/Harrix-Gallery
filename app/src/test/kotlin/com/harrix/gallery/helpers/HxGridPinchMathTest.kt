package com.harrix.gallery.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HxGridPinchMathTest {
    private fun columnsAt(start: Int, scale: Float, startDistance: Float = 400f): Float {
        val distance = startDistance * scale
        return HxGridPinchMath.columns(
            startColumns = start,
            adjustedStartDistance = startDistance,
            distanceBias = 0f,
            fingerDistance = distance,
        )
    }

    @Test
    fun startingDistanceKeepsColumnCountAndScaleReversesExactly() {
        assertEquals(3f, columnsAt(3, 1f), 0.0001f)
        val spread = columnsAt(3, 1.4f)
        val reversed = columnsAt(3, 1f / 1.4f)
        assertTrue(spread < 3f)
        assertTrue(reversed > 3f)
        // Reversing the pinch is an exact inverse in column space.
        assertEquals(9f, spread * reversed, 0.001f)
        assertEquals(1f, HxGridPinchMath.visualScale(HxGridPinchMath.baseSpan(spread), spread) * spread /
            HxGridPinchMath.baseSpan(spread), 0.0001f)
    }

    @Test
    fun onePinchCrossesMultipleColumnCounts() {
        // Pinch from 2 columns down to half the finger distance: 2 -> 4 columns.
        val c = columnsAt(2, 0.5f)
        assertEquals(4f, c, 0.0001f)
        assertEquals(4, HxGridPinchMath.nearestSpan(c))
        assertEquals(4, HxGridPinchMath.baseSpan(c))

        // And spreading from 5 columns to 2.5x finger distance: 5 -> 2 columns.
        val fewer = columnsAt(5, 2.5f)
        assertEquals(2f, fewer, 0.0001f)
    }

    @Test
    fun boundsAreElasticAndBounded() {
        val lower = HxGridPinchMath.applyElasticResistance(0.1f)
        assertTrue(lower < 1f)
        assertTrue(lower > 0.75f)
        val upper = HxGridPinchMath.applyElasticResistance(200f)
        assertTrue(upper > 20f)
        assertTrue(upper < 22f)
        assertEquals(1, HxGridPinchMath.nearestSpan(lower))
        assertEquals(20, HxGridPinchMath.nearestSpan(upper))

        // Ordinary range is untouched by the resistance curve.
        assertEquals(7.25f, HxGridPinchMath.applyElasticResistance(7.25f), 0.0001f)
    }

    @Test
    fun baseSpanStaysStableAtIntegerWithTinyJitter() {
        assertEquals(2, HxGridPinchMath.baseSpan(2f))
        assertEquals(2, HxGridPinchMath.baseSpan(2.001f))
        assertEquals(3, HxGridPinchMath.baseSpan(2.01f))
        assertEquals(20, HxGridPinchMath.baseSpan(21.7f))
        assertEquals(1, HxGridPinchMath.baseSpan(0.8f))
    }

    @Test
    fun customMaxColumnsCapsOrdinaryRangeAndElasticOverscroll() {
        val upper = HxGridPinchMath.applyElasticResistance(200f, maxColumns = 4)
        assertTrue(upper > 4f)
        assertTrue(upper < 6f)
        assertEquals(4, HxGridPinchMath.nearestSpan(upper, maxColumns = 4))
        assertEquals(4, HxGridPinchMath.baseSpan(4.2f, maxColumns = 4))
        assertEquals(4, HxGridPinchMath.targetSpan(4f, 80f, maxColumns = 4))
        assertEquals(1, HxGridPinchMath.targetSpan(1f, -80f, maxColumns = 4))
    }

    @Test
    fun releaseProjectionUsesVelocityButStaysInRange() {
        assertEquals(3, HxGridPinchMath.targetSpan(3f, 0f))
        assertEquals(2, HxGridPinchMath.targetSpan(2.42f, 0f))
        // Fast movement toward fewer columns carries past the halfway point.
        assertEquals(2, HxGridPinchMath.targetSpan(2.55f, -8f))
        // Fast movement toward more columns carries upward.
        assertEquals(4, HxGridPinchMath.targetSpan(3.42f, 8f))
        assertEquals(20, HxGridPinchMath.targetSpan(19.8f, 80f))
        assertEquals(1, HxGridPinchMath.targetSpan(1.2f, -80f))
        assertFalse(HxGridPinchMath.targetSpan(5f, 0f) == 6)
    }
}
