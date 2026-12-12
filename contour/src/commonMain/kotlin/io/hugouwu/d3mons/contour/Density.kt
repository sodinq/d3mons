package io.hugouwu.d3mons.contour

import io.hugouwu.d3mons.array.ticks
import io.hugouwu.d3mons.geometry.Point
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Point-density contours over a padded grid.
 *
 * Points are splatted bilinearly into a grid of `((width + 6 * bandwidth) >> k)` by `((height + 6 *
 * bandwidth) >> k)` cells, where `2^k` is the cell size, and the grid is blurred three times
 * horizontally and three times vertically (d3's box-blur approximation of a Gaussian). Ring
 * coordinates come back in input space via `p * 2^k - 3 * bandwidth`.
 */
public class Density<T>
internal constructor(
    private val xOf: (T) -> Double,
    private val yOf: (T) -> Double,
    private val weightOf: (T) -> Double,
    public val width: Double,
    public val height: Double,
    private val k: Int,
    private val radius: Double,
    public val thresholds: Thresholds,
) {
    /** Blur bandwidth in pixels, sqrt(r * (r + 1)) for blur radius . */
    public val bandwidth: Double
        get() = sqrt(radius * (radius + 1))

    /** Grid cell size in pixels, rounded down to a power of two like d3. */
    public val cellSize: Int
        get() = 1 shl k

    /** Number of grid cells across the padded domain. */
    public val gridWidth: Int
        get() = (width + radius * 6).toInt() shr k

    /** Number of grid cells down the padded domain. */
    public val gridHeight: Int
        get() = (height + radius * 6).toInt() shr k

    /** Copy with a different x accessor. */
    public fun x(accessor: (T) -> Double): Density<T> =
        Density(accessor, yOf, weightOf, width, height, k, radius, thresholds)

    /** Copy with a different y accessor. */
    public fun y(accessor: (T) -> Double): Density<T> =
        Density(xOf, accessor, weightOf, width, height, k, radius, thresholds)

    /** Copy with a per-point weight accessor; zero and NaN weights are skipped. */
    public fun weight(accessor: (T) -> Double): Density<T> =
        Density(xOf, yOf, accessor, width, height, k, radius, thresholds)

    /** Copy over a [width] x [height] pixel domain; both must be finite and non-negative. */
    public fun size(
        width: Double,
        height: Double,
    ): Density<T> {
        require(width.isFinite() && height.isFinite()) {
            "size must be finite, was $width x $height"
        }
        require(width >= 0 && height >= 0) { "size must be non-negative, was $width x $height" }
        return Density(xOf, yOf, weightOf, width, height, k, radius, thresholds)
    }

    /** Copy with a cell size of at least one pixel, rounded down to a power of two. */
    public fun cellSize(cellSize: Int): Density<T> {
        require(cellSize >= 1) { "cellSize must be at least 1, was $cellSize" }
        return Density(
            xOf,
            yOf,
            weightOf,
            width,
            height,
            floor(ln(cellSize.toDouble()) / LN2).toInt(),
            radius,
            thresholds,
        )
    }

    /** Copy with a blur bandwidth in pixels; must be finite and non-negative. */
    public fun bandwidth(bandwidth: Double): Density<T> {
        require(bandwidth.isFinite() && bandwidth >= 0) {
            "bandwidth must be non-negative, was $bandwidth"
        }
        return Density(
            xOf,
            yOf,
            weightOf,
            width,
            height,
            k,
            (sqrt(4 * bandwidth * bandwidth + 1) - 1) / 2,
            thresholds,
        )
    }

    /** Copy with an explicit threshold list. */
    public fun thresholds(vararg values: Double): Density<T> = thresholds(values.toList())

    /** Copy with an explicit threshold list. */
    public fun thresholds(values: List<Double>): Density<T> =
        Density(xOf, yOf, weightOf, width, height, k, radius, Thresholds.Values(values))

    /** Copy with [count] uniform thresholds. */
    public fun thresholds(count: Int): Density<T> {
        require(count >= 0) { "threshold count must be non-negative, was $count" }
        return Density(xOf, yOf, weightOf, width, height, k, radius, Thresholds.Count(count))
    }

    /** Contours the density of [data]; heights are reported in input space. */
    public operator fun invoke(data: List<T>): List<Contour> {
        val n = gridWidth
        val m = gridHeight
        if (n <= 0 || m <= 0) return emptyList()

        val values = FloatArray(n * m)
        val pow2k = 1.0 / (1 shl k)
        val offset = radius * 3.0

        for (element in data) {
            val xi = (xOf(element) + offset) * pow2k
            val yi = (yOf(element) + offset) * pow2k
            val wi = weightOf(element)
            if (wi == 0.0 || wi.isNaN() || !(xi >= 0 && xi < n && yi >= 0 && yi < m)) continue
            val x0 = floor(xi).toInt()
            val y0 = floor(yi).toInt()
            val xt = xi - x0 - 0.5
            val yt = yi - y0 - 0.5
            values[x0 + y0 * n] = (values[x0 + y0 * n] + (1 - xt) * (1 - yt) * wi).toFloat()
            values[x0 + 1 + y0 * n] = (values[x0 + 1 + y0 * n] + xt * (1 - yt) * wi).toFloat()
            values[x0 + 1 + (y0 + 1) * n] = (values[x0 + 1 + (y0 + 1) * n] + xt * yt * wi).toFloat()
            values[x0 + (y0 + 1) * n] = (values[x0 + (y0 + 1) * n] + (1 - xt) * yt * wi).toFloat()
        }

        blur2(values, n, m, radius * pow2k, radius * pow2k)

        val pow4k = (1 shl k).toDouble() * (1 shl k)
        val resolved =
            when (val declared = thresholds) {
                is Thresholds.Values -> declared.values
                is Thresholds.Count -> {
                    if (declared.count <= 0) {
                        emptyList()
                    } else {
                        ticks(
                            Double.MIN_VALUE,
                            (values.maxOrNull() ?: 0f).toDouble() / pow4k,
                            declared.count,
                        )
                    }
                }
                Thresholds.Sturges -> {
                    val count = ceil(ln(values.size.toDouble()) / LN2).toInt() + 1
                    ticks(Double.MIN_VALUE, (values.maxOrNull() ?: 0f).toDouble() / pow4k, count)
                }
            }
        if (resolved.isEmpty()) return emptyList()

        val scaled = resolved.map { it * pow4k }
        val grid = DoubleArray(values.size) { values[it].toDouble() }
        val contours = Contours(n, m, Thresholds.Values(scaled), true)(grid)
        val cell = (1 shl k).toDouble()
        return contours.mapIndexed { index, contour ->
            Contour(resolved[index], contour.polygons.map { transform(it, cell, offset) })
        }
    }

    private fun transform(
        rings: Rings,
        cell: Double,
        offset: Double,
    ): Rings {
        fun move(point: Point): Point = Point(point.x * cell - offset, point.y * cell - offset)
        return Rings(rings.exterior.map(::move), rings.holes.map { hole -> hole.map(::move) })
    }

    private companion object {
        const val LN2 = 0.6931471805599453
    }
}

/** Density contours for points of type [T] over a 960 x 500 domain with a 20px bandwidth. */
public fun <T> contourDensity(
    x: (T) -> Double,
    y: (T) -> Double,
    weight: (T) -> Double = { 1.0 },
): Density<T> =
    Density(
        xOf = x,
        yOf = y,
        weightOf = weight,
        width = 960.0,
        height = 500.0,
        k = 2,
        radius = 20.0,
        thresholds = Thresholds.Count(20),
    )

private fun blur2(
    values: FloatArray,
    width: Int,
    height: Int,
    rx: Double,
    ry: Double,
) {
    if (width == 0 || height == 0 || (rx == 0.0 && ry == 0.0)) return
    val temp = values.copyOf()

    if (rx != 0.0 && ry != 0.0) {
        val horizontal = blurKernel(rx)
        val vertical = blurKernel(ry)
        blurRows(temp, values, horizontal, width, height)
        blurRows(values, temp, horizontal, width, height)
        blurRows(temp, values, horizontal, width, height)
        blurColumns(values, temp, vertical, width, height)
        blurColumns(temp, values, vertical, width, height)
        blurColumns(values, temp, vertical, width, height)
    } else if (rx != 0.0) {
        val horizontal = blurKernel(rx)
        blurRows(values, temp, horizontal, width, height)
        blurRows(temp, values, horizontal, width, height)
        blurRows(values, temp, horizontal, width, height)
    } else {
        val vertical = blurKernel(ry)
        blurColumns(values, temp, vertical, width, height)
        blurColumns(temp, values, vertical, width, height)
        blurColumns(values, temp, vertical, width, height)
    }
}

private fun blurRows(
    target: FloatArray,
    source: FloatArray,
    kernel: (FloatArray, FloatArray, Int, Int, Int) -> Unit,
    width: Int,
    height: Int,
) {
    var y = 0
    while (y < width * height) {
        kernel(target, source, y, y + width, 1)
        y += width
    }
}

private fun blurColumns(
    target: FloatArray,
    source: FloatArray,
    kernel: (FloatArray, FloatArray, Int, Int, Int) -> Unit,
    width: Int,
    height: Int,
) {
    val size = width * height
    for (x in 0 until width) kernel(target, source, x, x + size, width)
}

private fun blurKernel(radius: Double): (FloatArray, FloatArray, Int, Int, Int) -> Unit {
    val radius0 = floor(radius).toInt()
    if (radius0.toDouble() == radius) {
        val width = 2 * radius0 + 1
        return { target, source, start, stopInclusive, step ->
            val stop = stopInclusive - step
            if (stop >= start) {
                var sum = radius0 * source[start].toDouble()
                val s = step * radius0
                var i = start
                var j = start + s
                while (i < j) {
                    sum += source[minOf(stop, i)]
                    i += step
                }
                i = start
                while (i <= stop) {
                    sum += source[minOf(stop, i + s)]
                    target[i] = (sum / width).toFloat()
                    sum -= source[maxOf(start, i - s)]
                    i += step
                }
            }
        }
    }

    val t = radius - radius0
    val width = 2 * radius + 1
    return { target, source, start, stopInclusive, step ->
        val stop = stopInclusive - step
        if (stop >= start) {
            var sum = radius0 * source[start].toDouble()
            val s0 = step * radius0
            val s1 = s0 + step
            var i = start
            var j = start + s0
            while (i < j) {
                sum += source[minOf(stop, i)]
                i += step
            }
            i = start
            while (i <= stop) {
                sum += source[minOf(stop, i + s0)]
                target[i] =
                    ((sum +
                            t *
                                (source[maxOf(start, i - s1)].toDouble() +
                                    source[minOf(stop, i + s1)].toDouble())) / width)
                        .toFloat()
                sum -= source[maxOf(start, i - s0)]
                i += step
            }
        }
    }
}
