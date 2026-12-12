package io.hugouwu.d3mons.delaunay

import io.hugouwu.d3mons.geometry.PathSink
import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.geometry.Rect
import kotlin.math.max
import kotlin.math.min

/*
 * Delaunay triangulation and Voronoi cells.
 *
 * The triangulation is Bowyer–Watson rather than Delaunator's sweep: for point sets with no four
 * cocircular sites the Delaunay triangulation is unique, so the triangles agree with d3 where it
 * matters, but the emission order does not. Voronoi cells are then clipped to the bounds, which is
 * the geometry d3-delaunay produces too.
 */

/** A Delaunay triangulation over an indexed point set, with Voronoi cells on demand. */
/** Builds a triangulation over [points]. */
public fun <T> delaunay(
    points: List<T>,
    x: (T) -> Double,
    y: (T) -> Double,
): Delaunay<T> = Delaunay(points, x, y)

public class Delaunay<T>
internal constructor(
    private val points: List<T>,
    private val x: (T) -> Double,
    private val y: (T) -> Double,
) {
    private val px: DoubleArray = DoubleArray(points.size) { x(points[it]) }
    private val py: DoubleArray = DoubleArray(points.size) { y(points[it]) }

    private val triangulation: Triangulation = Triangulation(px, py)

    /**
     * Triangle vertex indices, three per triangle, oriented counter-clockwise in math coordinates.
     */
    public val triangles: List<IntArray>
        get() = triangulation.triangles

    /** Convex hull site indices, in order. */
    public val hull: List<Int>
        get() = triangulation.hull

    public val size: Int
        get() = points.size

    public fun point(i: Int): Point = Point(px[i], py[i])

    /** Voronoi cells clipped to [bounds]. */
    public fun voronoi(bounds: Rect): Voronoi<T> = Voronoi(this, px, py, bounds)

    /** The index of the site nearest `(x, y)`. */
    public fun find(
        x: Double,
        y: Double,
    ): Int {
        var best = -1
        var bestDistance = Double.POSITIVE_INFINITY
        for (index in px.indices) {
            val dx = x - px[index]
            val dy = y - py[index]
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }

    /** Site indices sharing a triangle edge with [index]. */
    public fun neighbors(index: Int): List<Int> = triangulation.neighbors(index)
}

/** Voronoi polygons for the sites of a [Delaunay] triangulation. */
public class Voronoi<T>
internal constructor(
    private val delaunay: Delaunay<T>,
    private val px: DoubleArray,
    private val py: DoubleArray,
    public val bounds: Rect,
) {
    /** Clipped cell polygon per site, in the same order as the sites. */
    public val cells: List<List<Point>> = buildCells(px, py, bounds)

    public fun cell(i: Int): List<Point> = cells.getOrElse(i) { emptyList() }

    /** Whether `(x, y)` lies inside site [i]'s cell. */
    public fun contains(
        i: Int,
        x: Double,
        y: Double,
    ): Boolean = pointInPolygon(cell(i), x, y)

    /** The site whose cell contains `(x, y)`, or the nearest site when outside every cell. */
    public fun find(
        x: Double,
        y: Double,
    ): Int {
        cells.forEachIndexed { index, cell -> if (pointInPolygon(cell, x, y)) return index }
        return delaunay.find(x, y)
    }

    /** Sites whose cells share an edge with site [i]. */
    public fun neighbors(i: Int): List<Int> = delaunay.neighbors(i)

    /** Appends site [i]'s cell to [sink] as a closed polygon. */
    public fun renderCell(
        i: Int,
        sink: PathSink,
    ) {
        val cell = cell(i)
        if (cell.isEmpty()) return
        sink.moveTo(cell[0].x, cell[0].y)
        for (index in 1 until cell.size) sink.lineTo(cell[index].x, cell[index].y)
        sink.close()
    }

    private fun buildCells(
        xs: DoubleArray,
        ys: DoubleArray,
        bounds: Rect,
    ): List<List<Point>> {
        val boundsPolygon =
            listOf(
                Point(bounds.left, bounds.top),
                Point(bounds.right, bounds.top),
                Point(bounds.right, bounds.bottom),
                Point(bounds.left, bounds.bottom),
            )

        return List(xs.size) { site ->
            var polygon = boundsPolygon
            for (other in xs.indices) {
                if (other == site) continue
                val nx = xs[other] - xs[site]
                val ny = ys[other] - ys[site]
                if (nx == 0.0 && ny == 0.0) continue
                val limit =
                    (xs[other] * xs[other] + ys[other] * ys[other] -
                        xs[site] * xs[site] -
                        ys[site] * ys[site]) / 2.0
                polygon = clipHalfPlane(polygon, nx, ny, limit)
                if (polygon.isEmpty()) return@List emptyList()
            }
            polygon
        }
    }

    private fun clipHalfPlane(
        polygon: List<Point>,
        nx: Double,
        ny: Double,
        limit: Double,
    ): List<Point> {
        if (polygon.isEmpty()) return polygon
        val output = mutableListOf<Point>()
        var previous = polygon.last()
        var previousInside = nx * previous.x + ny * previous.y <= limit
        for (current in polygon) {
            val currentInside = nx * current.x + ny * current.y <= limit
            if (currentInside != previousInside) {
                val from = nx * previous.x + ny * previous.y - limit
                val to = nx * current.x + ny * current.y - limit
                val t = from / (from - to)
                output +=
                    Point(
                        previous.x + (current.x - previous.x) * t,
                        previous.y + (current.y - previous.y) * t,
                    )
            }
            if (currentInside) output += current
            previous = current
            previousInside = currentInside
        }
        return output
    }
}

private fun pointInPolygon(
    polygon: List<Point>,
    x: Double,
    y: Double,
): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val pi = polygon[i]
        val pj = polygon[j]
        if ((pi.y > y) != (pj.y > y) && x < (pj.x - pi.x) * (y - pi.y) / (pj.y - pi.y) + pi.x) {
            inside = !inside
        }
        j = i
    }
    return inside
}

private fun circumcenter(
    xs: DoubleArray,
    ys: DoubleArray,
    triangle: IntArray,
): Point? {
    val ax = xs[triangle[0]]
    val ay = ys[triangle[0]]
    val bx = xs[triangle[1]]
    val by = ys[triangle[1]]
    val cx = xs[triangle[2]]
    val cy = ys[triangle[2]]
    val d = 2.0 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
    if (d == 0.0) return null
    val a2 = ax * ax + ay * ay
    val b2 = bx * bx + by * by
    val c2 = cx * cx + cy * cy
    val ux = (a2 * (by - cy) + b2 * (cy - ay) + c2 * (ay - by)) / d
    val uy = (a2 * (cx - bx) + b2 * (ax - cx) + c2 * (bx - ax)) / d
    return Point(ux, uy)
}

/** Bowyer–Watson insertion with a super triangle; triangles hold only real site indices. */
private class Triangulation(
    private val px: DoubleArray,
    private val py: DoubleArray,
) {
    private val n: Int = px.size
    val triangles: List<IntArray>
    val hull: List<Int>

    private val allX: DoubleArray
    private val allY: DoubleArray

    private val neighbours: List<MutableSet<Int>>

    init {
        val work = mutableListOf<IntArray>()
        if (n >= 3) {
            val minX = px.min()
            val maxX = px.max()
            val minY = py.min()
            val maxY = py.max()
            val delta = max(maxX - minX, maxY - minY) * 20.0 + 1.0
            val midX = (minX + maxX) / 2.0
            val midY = (minY + maxY) / 2.0
            allX =
                DoubleArray(n + 3) {
                    if (it < n) px[it]
                    else if (it == n) midX - delta else if (it == n + 1) midX + delta else midX
                }
            allY =
                DoubleArray(n + 3) {
                    if (it < n) py[it]
                    else if (it == n) midY - delta
                    else if (it == n + 1) midY - delta else midY + delta
                }

            work += intArrayOf(n, n + 1, n + 2)
            for (site in 0 until n) {
                val bad = work.filter { inCircumcircle(it, site) }
                if (bad.isEmpty()) continue
                val edges = mutableMapOf<Long, IntArray>()
                for (triangle in bad) {
                    addEdge(edges, triangle[0], triangle[1])
                    addEdge(edges, triangle[1], triangle[2])
                    addEdge(edges, triangle[2], triangle[0])
                }
                work.removeAll { candidate -> bad.any { it.contentEquals(candidate) } }
                for (edge in edges.values) {
                    if (edge.size == 4) continue
                    val u = edge[0]
                    val v = edge[1]
                    work +=
                        if (orient(u, v, site) > 0.0) intArrayOf(u, v, site)
                        else intArrayOf(v, u, site)
                }
            }
            work.removeAll { triangle -> triangle.any { it >= n } }
        } else {
            allX = px
            allY = py
        }

        triangles = work
        neighbours = List(n) { mutableSetOf() }
        for (triangle in triangles) {
            neighbours[triangle[0]] += triangle[1]
            neighbours[triangle[0]] += triangle[2]
            neighbours[triangle[1]] += triangle[0]
            neighbours[triangle[1]] += triangle[2]
            neighbours[triangle[2]] += triangle[0]
            neighbours[triangle[2]] += triangle[1]
        }
        hull = computeHull()
    }

    fun neighbors(index: Int): List<Int> = neighbours.getOrElse(index) { emptySet() }.toList()

    private fun addEdge(
        edges: MutableMap<Long, IntArray>,
        a: Int,
        b: Int,
    ) {
        val key = if (a < b) a.toLong() * 1_000_000L + b else b.toLong() * 1_000_000L + a
        val existing = edges[key]
        if (existing == null) {
            edges[key] = intArrayOf(a, b)
        } else {
            edges[key] = intArrayOf(existing[0], existing[1], 0, 0)
        }
    }

    private fun orient(
        a: Int,
        b: Int,
        c: Int,
    ): Double {
        val ax = allX[a]
        val ay = allY[a]
        return (allX[b] - ax) * (allY[c] - ay) - (allY[b] - ay) * (allX[c] - ax)
    }

    private fun inCircumcircle(
        triangle: IntArray,
        site: Int,
    ): Boolean {
        val ax = allX[triangle[0]]
        val ay = allY[triangle[0]]
        val bx = allX[triangle[1]]
        val by = allY[triangle[1]]
        val cx = allX[triangle[2]]
        val cy = allY[triangle[2]]
        val pxr = allX[site] - ax
        val pyr = allY[site] - ay
        val bxr = bx - ax
        val byr = by - ay
        val cxr = cx - ax
        val cyr = cy - ay
        val det =
            (pxr * pxr + pyr * pyr) * (bxr * cyr - cxr * byr) -
                (bxr * bxr + byr * byr) * (pxr * cyr - cxr * pyr) +
                (cxr * cxr + cyr * cyr) * (pxr * byr - bxr * pyr)
        return det < 0.0
    }

    private fun computeHull(): List<Int> {
        if (n <= 1) return (0 until n).toList()
        val order = (0 until n).sortedWith(compareBy({ px[it] }, { py[it] }))
        if (n == 2) return order
        fun cross(o: Int, a: Int, b: Int): Double =
            (px[a] - px[o]) * (py[b] - py[o]) - (py[a] - py[o]) * (px[b] - px[o])
        val lower = mutableListOf<Int>()
        for (site in order) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), site) <= 0.0) {
                lower.removeAt(lower.size - 1)
            }
            lower += site
        }
        val upper = mutableListOf<Int>()
        for (site in order.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), site) <= 0.0) {
                upper.removeAt(upper.size - 1)
            }
            upper += site
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        val hull = lower + upper
        return if (hull.isEmpty()) listOf(0) else hull
    }
}
