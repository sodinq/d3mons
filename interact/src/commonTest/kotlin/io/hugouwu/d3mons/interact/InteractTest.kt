package io.hugouwu.d3mons.interact

import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InteractTest {
    @Test
    fun scalingKeepsThePointUnderThePointerFixed() {
        val transform = ZoomTransform(k = 2.0, tx = 10.0, ty = 20.0)
        val at = Point(100.0, 50.0)
        val world = transform.invert(at)

        val zoomed = Zooms.scaleAt(transform, 1.5, at)

        val after = zoomed.apply(world)
        assertTrue(
            abs(after.x - at.x) < 1e-9 && abs(after.y - at.y) < 1e-9,
            "point moved to $after",
        )
        assertEquals(3.0, zoomed.k, 1e-12)
    }

    @Test
    fun scalingClampsToLimits() {
        val transform = ZoomTransform(k = 2.0)
        val limits = ZoomLimits(minK = 0.5, maxK = 4.0)

        assertEquals(4.0, Zooms.scaleAt(transform, 10.0, Point.Zero, limits).k, 1e-12)
        assertEquals(0.5, Zooms.scaleAt(transform, 0.01, Point.Zero, limits).k, 1e-12)
    }

    @Test
    fun translationIsClampedToTheExtent() {
        val limits =
            ZoomLimits(
                viewport = Rect(0.0, 0.0, 100.0, 100.0),
                translateExtent = Rect(-50.0, -50.0, 150.0, 150.0),
            )
        val transform = ZoomTransform(k = 1.0)

        val moved = Zooms.translate(transform, 1000.0, -1000.0, limits)

        assertEquals(50.0, moved.tx, 1e-12)
        assertEquals(-50.0, moved.ty, 1e-12)
    }

    @Test
    fun fitCentresContent() {
        val fit = Zooms.fit(Rect(0.0, 0.0, 200.0, 100.0), Rect(0.0, 0.0, 400.0, 400.0))

        assertEquals(2.0, fit.k, 1e-12)
        assertEquals(0.0, fit.apply(Point(0.0, 0.0)).x, 1e-12)
        assertEquals(100.0, fit.apply(Point(0.0, 0.0)).y, 1e-12)
    }

    @Test
    fun brushNormalizesAndClamps() {
        val extent = Rect(0.0, 0.0, 100.0, 100.0)
        val state = Brushes.move(Brushes.begin(Point(80.0, 70.0)), Point(120.0, 20.0), extent)

        assertEquals(Rect(80.0, 20.0, 100.0, 70.0), state.selection)
        assertEquals(null, Brushes.clear().selection)
    }

    @Test
    fun dragAppliesThePointerDelta() {
        val drag = Drags.begin(subject = Point(10.0, 10.0), at = Point(100.0, 100.0))

        assertEquals(Point(15.0, 7.0), drag.moved(Point(105.0, 97.0)))
        assertEquals(Point(5.0, -3.0), drag.delta(Point(105.0, 97.0)))
    }
}
