package com.harrix.gallery.helpers

import org.junit.Assert.assertEquals
import org.junit.Test

class HxMotionTest {
    @Test
    fun springUsesRequestedFinalPosition() {
        assertEquals(0.97f, HxMotion.spring(0.97f).finalPosition, 0f)
        assertEquals(1f, HxMotion.spring(1f).finalPosition, 0f)
    }
}
