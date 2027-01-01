package com.dayone.app

import com.dayone.app.camera.FrameGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class FrameGeometryTest {

    /** Where an image pixel shows up on screen, done the long way round as a check. */
    private fun onScreen(x: Float, y: Float, imageW: Int, imageH: Int, viewW: Int, viewH: Int): Pair<Float, Float> {
        val scale = max(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
        return (x * scale - (imageW * scale - viewW) / 2f) to (y * scale - (imageH * scale - viewH) / 2f)
    }

    @Test
    fun `the crop is the square that was outlined on screen`() {
        val images = listOf(3000 to 4000, 2160 to 3840, 4000 to 3000, 3000 to 3000)
        val screens = listOf(1080 to 2280, 1080 to 1920, 2280 to 1080, 1200 to 1600, 1000 to 1000)
        for ((iw, ih) in images) for ((vw, vh) in screens) {
            val label = "image ${iw}x$ih on ${vw}x$vh"
            val frame = FrameGeometry.frameOn(vw.toFloat(), vh.toFloat())
            val box = FrameGeometry.frameInImage(iw, ih, vw, vh)
            val (left, top) = onScreen(box.left.toFloat(), box.top.toFloat(), iw, ih, vw, vh)
            val (right, bottom) = onScreen(
                (box.left + box.side).toFloat(), (box.top + box.side).toFloat(), iw, ih, vw, vh
            )
            assertTrue("$label left", abs(left - frame.left) < 2f)
            assertTrue("$label top", abs(top - frame.top) < 2f)
            assertTrue("$label right", abs(right - (frame.left + frame.side)) < 2f)
            assertTrue("$label bottom", abs(bottom - (frame.top + frame.side)) < 2f)
        }
    }

    @Test
    fun `the crop never leaves the image`() {
        for (iw in listOf(1, 7, 480, 3001)) for (ih in listOf(1, 9, 640, 4003))
            for (vw in listOf(1, 320, 1080)) for (vh in listOf(1, 480, 2400)) {
                val box = FrameGeometry.frameInImage(iw, ih, vw, vh)
                assertTrue(box.side >= 1 && box.left >= 0 && box.top >= 0)
                assertTrue(box.left + box.side <= iw && box.top + box.side <= ih)
            }
    }

    @Test
    fun `projects from earlier versions keep the crop they always had`() {
        assertEquals(FrameGeometry.PixelBox(0, 333, 3000), FrameGeometry.legacySquare(3000, 4000))
        assertEquals(FrameGeometry.PixelBox(500, 0, 3000), FrameGeometry.legacySquare(4000, 3000))
    }

    @Test
    fun `an unmeasured viewfinder falls back instead of dividing by zero`() {
        assertEquals(FrameGeometry.legacySquare(3000, 4000), FrameGeometry.frameInImage(3000, 4000, 0, 0))
    }
}
