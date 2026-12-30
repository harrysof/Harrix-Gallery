package com.harrix.gallery.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class HxVideoControlsStyleTest {

    @Test
    @Config(sdk = [30])
    fun blurFallsBackToGlossyBeforeAndroidTwelve() {
        assertFalse(supportsRealtimeVideoBlur())
        assertEquals(HxVideoControlsStyle.GLOSSY, effectiveVideoControlsStyle(HxVideoControlsStyle.BLUR.prefValue))
        assertEquals(HxVideoControlsStyle.GLOSSY, effectiveVideoControlsStyle(HxVideoControlsStyle.GLOSSY.prefValue))
        assertEquals(HxVideoControlsStyle.TRANSPARENT, effectiveVideoControlsStyle(HxVideoControlsStyle.TRANSPARENT.prefValue))
    }

    @Test
    @Config(sdk = [31])
    fun blurIsAvailableOnAndroidTwelve() {
        assertTrue(supportsRealtimeVideoBlur())
        assertEquals(HxVideoControlsStyle.BLUR, effectiveVideoControlsStyle(HxVideoControlsStyle.BLUR.prefValue))
    }
}
