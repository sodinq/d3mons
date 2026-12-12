package io.hugouwu.d3mons.contour

import io.hugouwu.d3mons.array.extent
import io.hugouwu.d3mons.array.nice
import io.hugouwu.d3mons.array.ticks
import io.hugouwu.d3mons.geometry.PathSink
import io.hugouwu.d3mons.geometry.Point
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.sign

/**
 * Threshold selection for [Contours].
 *
 * [Sturges] derives a count from the number of values; [Count] asks for that many uniform
 * thresholds; [Values] uses explicit iso values.
 */
public sealed interface Thresholds {
    /** Sturges' rule over the value count, then uniform ticks (d3's default). */
    public data object Sturges : Thresholds

    /** [count] uniformly spaced thresholds over the nice extent of the values. */
    public data class Count(
        public val count: Int,
    ) : Thresholds

    /** Explicit thresholds, sorted ascending before use. */
    public data class Values(
        public val values: List<Double>,
    ) : Thresholds
}

/** One contour polygon: an exterior ring plus the holes it contains. */
public class Rings(
    public val exterior: List<Point>,
    public val holes: List<List<Point>>,
) {
    /** Appends every ring to [sink] as a closed subpath. */
    public fun render(sink: PathSink) {
        emitRing(sink, exterior)
        for (hole in holes) emitRing(sink, hole)
    }
}

/**
 * One iso contour: the polygons whose area is at or above [value].
 *
 * Rings that touch each other at a grid crossing are split exactly as d3 splits them; a hole is
 * attached to the first polygon containing it.
 */
public class Contour(
    public val value: Double,
    public val polygons: List<Rings>,
) {
    /** Whether this threshold produced no polygon. */
    public val isEmpty: Boolean
        get() = polygons.isEmpty()

    /** Appends all polygons to [sink]. */
    public fun render(sink: PathSink) {
        for (polygon in polygons) polygon.render(sink)
    }
}

/**
 * Marching-squares contour generator over a row-major `width * height` grid.
 *
 * Immutable: [size], [thresholds] and [smooth] return copies. Evaluating with a grid whose length
 * differs from `width * height` throws [IllegalArgumentException].
 */
public class Contours
internal constructor(
    public val width: Int,
    public val height: Int,
    public val thresholds: Thresholds,
    public val smooth: Boolean,
) {
    /** Same thresholds and smoothing over a [width] x [height] grid. */
    public fun size(
        width: Int,
        height: Int,
    ): Contours {
        require(width >= 0) { "width must be non-negative, was $width" }
        require(height >= 0) { "height must be non-negative, was $height" }
        return Contours(width, height, thresholds, smooth)
    }

    /** Uniform thresholds: [count] ticks over the nice extent. */
    public fun thresholds(count: Int): Contours {
        require(count >= 0) { "threshold count must be non-negative, was $count" }
        return Contours(width, height, Thresholds.Count(count), smooth)
    }

    /** Explicit thresholds; the list is copied and sorted. */
    public fun thresholds(values: List<Double>): Contours =
        Contours(width, height, Thresholds.Values(values), smooth)

    /** Explicit thresholds; kept in ascending order. */
    public fun thresholds(vararg values: Double): Contours = thresholds(values.toList())

    /** Whether corner coordinates are interpolated onto the iso value (default true). */
    public fun smooth(enabled: Boolean): Contours = Contours(width, height, thresholds, enabled)

    /** Computes one [Contour] per threshold. */
    public operator fun invoke(values: DoubleArray): List<Contour> {
        require(values.size == width * height) {
            "values must have ${width * height} entries for a ${width}x$height grid, was ${values.size}"
        }
        if (width == 0 || height == 0)
            return resolvedThresholds(values).map { Contour(it, emptyList()) }
        return resolvedThresholds(values).map { contour(values, it) }
    }

    /** [invoke] for a list, which must also hold `width * height` values. */
    public operator fun invoke(values: List<Double>): List<Contour> = invoke(values.toDoubleArray())

    private fun resolvedThresholds(values: DoubleArray): List<Double> {
        val explicit =
            when (val declared = thresholds) {
                is Thresholds.Values -> return declared.values.sorted()
                is Thresholds.Count -> declared.count
                Thresholds.Sturges ->
                    if (values.isEmpty()) 0 else ceil(ln(values.size.toDouble()) / LN2).toInt() + 1
            }
        if (explicit <= 0) return emptyList()
        val span =
            extent(values.asSequence().filter { it.isFinite() }.toList()) ?: return emptyList()
        val (low, high) = span
        if (!low.isFinite() || !high.isFinite() || low == high) return emptyList()
        val niceSpan = nice(low, high, explicit)
        val result = ticks(niceSpan.start, niceSpan.end, explicit).toMutableList()
        while (result.isNotEmpty() && result.last() >= high) result.removeAt(result.size - 1)
        while (result.size >= 2 && result[1] < low) result.removeAt(0)
        return result
    }

    private fun contour(
        values: DoubleArray,
        value: Double,
    ): Contour {
        val polygons = mutableListOf<MutableList<MutableList<Point>>>()
        val holes = mutableListOf<MutableList<Point>>()

        isorings(values, value) { ring ->
            if (smooth) smoothLinear(ring, values, value)
            if (area(ring) > 0) polygons += mutableListOf(ring) else holes += ring
        }

        for (hole in holes) {
            for (polygon in polygons) {
                if (contains(polygon[0], hole) != -1) {
                    polygon += hole
                    break
                }
            }
        }

        return Contour(value, polygons.map { Rings(it.first(), it.drop(1)) })
    }

    private fun isorings(
        values: DoubleArray,
        value: Double,
        emit: (MutableList<Point>) -> Unit,
    ) {
        val fragmentByStart = HashMap<Int, Fragment>()
        val fragmentByEnd = HashMap<Int, Fragment>()
        val dx = width
        val dy = height
        if (dx < 2 || dy < 2) return

        fun index(point: Point): Int = (point.x * 2).toInt() + (point.y * (dx + 1) * 4).toInt()

        fun stitch(
            segment: DoubleArray,
            x: Int,
            y: Int,
        ) {
            val start = Point(segment[0] + x, segment[1] + y)
            val end = Point(segment[2] + x, segment[3] + y)
            val startIndex = index(start)
            val endIndex = index(end)
            var f = fragmentByEnd[startIndex]
            if (f != null) {
                val g = fragmentByStart[endIndex]
                if (g != null) {
                    fragmentByEnd.remove(f.end)
                    fragmentByStart.remove(g.start)
                    if (f === g) {
                        f.ring += end
                        emit(f.ring)
                    } else {
                        val joined = Fragment(f.start, g.end, (f.ring + g.ring).toMutableList())
                        fragmentByStart[f.start] = joined
                        fragmentByEnd[g.end] = joined
                    }
                } else {
                    fragmentByEnd.remove(f.end)
                    f.ring += end
                    f.end = endIndex
                    fragmentByEnd[endIndex] = f
                }
                return
            }
            f = fragmentByStart[endIndex]
            if (f != null) {
                val g = fragmentByEnd[startIndex]
                if (g != null) {
                    fragmentByStart.remove(f.start)
                    fragmentByEnd.remove(g.end)
                    if (f === g) {
                        f.ring += end
                        emit(f.ring)
                    } else {
                        val joined = Fragment(g.start, f.end, (g.ring + f.ring).toMutableList())
                        fragmentByStart[g.start] = joined
                        fragmentByEnd[f.end] = joined
                    }
                } else {
                    fragmentByStart.remove(f.start)
                    f.ring.add(0, start)
                    f.start = startIndex
                    fragmentByStart[startIndex] = f
                }
                return
            }
            val fragment = Fragment(startIndex, endIndex, mutableListOf(start, end))
            fragmentByStart[startIndex] = fragment
            fragmentByEnd[endIndex] = fragment
        }

        var x = -1
        var y = -1
        var t0: Boolean
        var t1: Boolean
        var t2: Boolean
        var t3: Boolean

        t1 = above(values[0], value)
        for (segment in CASES[t1.toCase(2)]) stitch(segment, x, y)
        while (++x < dx - 1) {
            t0 = t1
            t1 = above(values[x + 1], value)
            for (segment in CASES[t0.toCase(1) or t1.toCase(2)]) stitch(segment, x, y)
        }
        for (segment in CASES[t1.toCase(1)]) stitch(segment, x, y)

        while (++y < dy - 1) {
            x = -1
            t1 = above(values[y * dx + dx], value)
            t2 = above(values[y * dx], value)
            for (segment in CASES[t1.toCase(2) or t2.toCase(4)]) stitch(segment, x, y)
            while (++x < dx - 1) {
                t0 = t1
                t1 = above(values[y * dx + dx + x + 1], value)
                t3 = t2
                t2 = above(values[y * dx + x + 1], value)
                for (segment in
                    CASES[t0.toCase(1) or t1.toCase(2) or t2.toCase(4) or t3.toCase(8)]) {
                    stitch(segment, x, y)
                }
            }
            for (segment in CASES[t1.toCase(1) or t2.toCase(8)]) stitch(segment, x, y)
        }

        x = -1
        t2 = at(values, y * dx) >= value
        for (segment in CASES[t2.toCase(4)]) stitch(segment, x, y)
        while (++x < dx - 1) {
            t3 = t2
            t2 = above(values[y * dx + x + 1], value)
            for (segment in CASES[t2.toCase(4) or t3.toCase(8)]) stitch(segment, x, y)
        }
        for (segment in CASES[t2.toCase(8)]) stitch(segment, x, y)
    }

    private fun smoothLinear(
        ring: MutableList<Point>,
        values: DoubleArray,
        value: Double,
    ) {
        var xt: Double
        var yt: Double
        for (index in ring.indices) {
            val point = ring[index]
            val x = point.x
            val y = point.y
            xt = x.toInt().toDouble()
            yt = y.toInt().toDouble()
            val v1 = valid(at(values, yt.toInt() * width + xt.toInt()))
            var nx = x
            var ny = y
            if (x > 0 && x < width && xt == x) {
                nx = smooth1(x, valid(at(values, yt.toInt() * width + xt.toInt() - 1)), v1, value)
            }
            if (y > 0 && y < height && yt == y) {
                ny = smooth1(y, valid(at(values, (yt.toInt() - 1) * width + xt.toInt())), v1, value)
            }
            if (nx != x || ny != y) ring[index] = Point(nx, ny)
        }
    }

    private class Fragment(
        var start: Int,
        var end: Int,
        val ring: MutableList<Point>,
    )

    private companion object {
        const val LN2 = 0.6931471805599453

        /** Iso-segment table, indexed by the four corner bits (d3's `cases`). */
        val CASES: Array<Array<DoubleArray>> =
            arrayOf(
                arrayOf(),
                arrayOf(doubleArrayOf(1.0, 1.5, 0.5, 1.0)),
                arrayOf(doubleArrayOf(1.5, 1.0, 1.0, 1.5)),
                arrayOf(doubleArrayOf(1.5, 1.0, 0.5, 1.0)),
                arrayOf(doubleArrayOf(1.0, 0.5, 1.5, 1.0)),
                arrayOf(doubleArrayOf(1.0, 1.5, 0.5, 1.0), doubleArrayOf(1.0, 0.5, 1.5, 1.0)),
                arrayOf(doubleArrayOf(1.0, 0.5, 1.0, 1.5)),
                arrayOf(doubleArrayOf(1.0, 0.5, 0.5, 1.0)),
                arrayOf(doubleArrayOf(0.5, 1.0, 1.0, 0.5)),
                arrayOf(doubleArrayOf(1.0, 1.5, 1.0, 0.5)),
                arrayOf(doubleArrayOf(0.5, 1.0, 1.0, 0.5), doubleArrayOf(1.5, 1.0, 1.0, 1.5)),
                arrayOf(doubleArrayOf(1.5, 1.0, 1.0, 0.5)),
                arrayOf(doubleArrayOf(0.5, 1.0, 1.5, 1.0)),
                arrayOf(doubleArrayOf(1.0, 1.5, 1.5, 1.0)),
                arrayOf(doubleArrayOf(0.5, 1.0, 1.0, 1.5)),
                arrayOf(),
            )

        fun Boolean.toCase(bit: Int): Int = if (this) bit else 0

        fun area(ring: List<Point>): Double {
            if (ring.isEmpty()) return 0.0
            var total = ring[ring.size - 1].y * ring[0].x - ring[ring.size - 1].x * ring[0].y
            for (index in 1 until ring.size) {
                total += ring[index - 1].y * ring[index].x - ring[index - 1].x * ring[index].y
            }
            return total
        }

        fun contains(
            ring: List<Point>,
            hole: List<Point>,
        ): Int {
            for (point in hole) {
                val result = ringContains(ring, point)
                if (result != 0) return result
            }
            return 0
        }

        fun ringContains(
            ring: List<Point>,
            point: Point,
        ): Int {
            var contains = -1
            var j = ring.size - 1
            for (i in ring.indices) {
                val pi = ring[i]
                val pj = ring[j]
                if (segmentContains(pi, pj, point)) return 0
                if (
                    (pi.y > point.y) != (pj.y > point.y) &&
                        point.x < (pj.x - pi.x) * (point.y - pi.y) / (pj.y - pi.y) + pi.x
                ) {
                    contains = -contains
                }
                j = i
            }
            return contains
        }

        fun segmentContains(
            a: Point,
            b: Point,
            c: Point,
        ): Boolean {
            if ((b.x - a.x) * (c.y - a.y) != (c.x - a.x) * (b.y - a.y)) return false
            return if (a.x == b.x) within(a.y, c.y, b.y) else within(a.x, c.x, b.x)
        }

        fun within(
            p: Double,
            q: Double,
            r: Double,
        ): Boolean = (p <= q && q <= r) || (r <= q && q <= p)

        fun above(
            value: Double,
            threshold: Double,
        ): Boolean = !value.isNaN() && value >= threshold

        fun at(
            values: DoubleArray,
            index: Int,
        ): Double = if (index < 0 || index >= values.size) Double.NaN else values[index]

        fun valid(value: Double): Double = if (value.isNaN()) Double.NEGATIVE_INFINITY else value

        fun smooth1(
            x: Double,
            v0: Double,
            v1: Double,
            value: Double,
        ): Double {
            val a = value - v0
            val b = v1 - v0
            val d = if (a.isFinite() || b.isFinite()) a / b else sign(a) / sign(b)
            return if (d.isNaN()) x else x + d - 0.5
        }
    }
}

private fun emitRing(
    sink: PathSink,
    ring: List<Point>,
) {
    if (ring.isEmpty()) return
    sink.moveTo(ring[0].x, ring[0].y)
    for (index in 1 until ring.size) sink.lineTo(ring[index].x, ring[index].y)
    sink.close()
}

/** A contour generator over a 1x1 grid; call [Contours.size] before use. */
public fun contours(): Contours = Contours(1, 1, Thresholds.Sturges, true)
