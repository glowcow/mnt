package dev.glowcow.mnt.ui.photo

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomStateTest {
    private fun state(w: Float, h: Float) = ZoomState().apply {
        viewport = IntSize(1080, 2400)
        width = w
        height = h
    }

    @Test fun doubleTapFillsThenShowsPixelsThenFits() {
        // A 4:3 photo on a tall phone: fit by the width, fill by the height, then one pixel to one.
        val zoomed = state(4000f, 3000f)
        val fill = zoomed.nextStep()
        assertEquals(2400f / 3000f / zoomed.fit, fill, 1e-4f)
        zoomed.zoom = fill
        assertEquals(1f / zoomed.fit, zoomed.nextStep(), 1e-4f)
        zoomed.zoom = 1f / zoomed.fit
        assertEquals(1f, zoomed.nextStep(), 1e-6f)
    }

    @Test fun aSmallPictureSkipsPixelsBelowTheFit() {
        // 800×600 is already grown to fit, so one pixel to one would be smaller: only the fill is left.
        val zoomed = state(800f, 600f)
        val fill = zoomed.nextStep()
        assertEquals(4f / zoomed.fit, fill, 1e-4f)
        zoomed.zoom = fill
        assertEquals(1f, zoomed.nextStep(), 1e-6f)
    }
}
