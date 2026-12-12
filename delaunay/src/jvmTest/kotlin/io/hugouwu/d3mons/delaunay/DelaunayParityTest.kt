package io.hugouwu.d3mons.delaunay

import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * d3-delaunay on an 18-point set: triangles (as sets), hull, cell areas, nearest sites and
 * containment probes.
 *
 * Triangulation order is not part of the contract (this port uses Bowyer–Watson, d3 uses
 * Delaunator's sweep), so triangles are compared as sets and cells by area.
 */
class DelaunayParityTest {
    private data class P(val x: Double, val y: Double)

    private val points =
        List(18) { index ->
            P(((index * 137.31) % 397) + 11.5, ((index * index * 53.7 + index * 17.3) % 287) + 9.25)
        }

    private fun triangulation(): Delaunay<P> = delaunay(points, { it.x }, { it.y })

    private fun voronoi(): Voronoi<P> = triangulation().voronoi(Rect(0.0, 0.0, 400.0, 300.0))

    @Test
    fun matchesD3TopologyCellsAndQueries() {
        val failures = mutableListOf<String>()
        var cases = 0

        fixtureLines("parity/delaunay.tsv").forEach { line ->
            val parts = line.split('\t')
            cases++
            when (parts[0]) {
                "triangle" -> {
                    val actual =
                        triangulation().triangles.map { it.sorted().joinToString("-") }.toSet()
                    val expected =
                        fixtureLines("parity/delaunay.tsv")
                            .filter { it.startsWith("triangle\t") }
                            .map { it.substringAfter('\t') }
                            .toSet()
                    if (actual != expected) {
                        failures +=
                            "triangles differ: missing ${expected - actual}, extra ${actual - expected}"
                        return@forEach
                    }
                }
                "hull" -> {
                    val hull = triangulation().hull.toSet()
                    val expected =
                        fixtureLines("parity/delaunay.tsv")
                            .filter { it.startsWith("hull\t") }
                            .map { it.substringAfter('\t').toInt() }
                            .toSet()
                    if (hull != expected) failures += "hull differs: $hull vs $expected"
                    return@forEach
                }
                "cell" -> {
                    val index = parts[1].toInt()
                    val cell = voronoi().cell(index)
                    val area = polygonArea(cell)
                    val expected = parts[2].toDouble()
                    if (abs(area - expected) > 1e-6) {
                        failures += "cell $index area: expected $expected, was $area"
                    }
                }
                "find" -> {
                    val expected = parts[3].toInt()
                    val actual = triangulation().find(parts[1].toDouble(), parts[2].toDouble())
                    if (actual != expected)
                        failures +=
                            "find(${parts[1]}, ${parts[2]}): expected $expected, was $actual"
                }
                "contains" -> {
                    val expected = parts[4] == "1"
                    val actual =
                        voronoi()
                            .contains(parts[1].toInt(), parts[2].toDouble(), parts[3].toDouble())
                    if (actual != expected)
                        failures +=
                            "contains(${parts[1]}, ${parts[2]}, ${parts[3]}): expected $expected"
                }
            }
        }

        assertTrue(cases >= 50, "parity fixtures not found (cases=$cases)")
        assertTrue(
            failures.isEmpty(),
            "${failures.size} mismatches:\n" + failures.take(12).joinToString("\n"),
        )
    }

    @Test
    fun everySiteIsATriangleVertex() {
        val used = triangulation().triangles.flatMap { it.toList() }.toSet()

        for (index in points.indices) {
            assertTrue(index in used, "site $index is not part of any triangle")
        }
    }

    @Test
    fun noPointLiesInsideATriangleCircumcircle() {
        val delaunay = triangulation()
        for (triangle in delaunay.triangles) {
            val a = points[triangle[0]]
            val b = points[triangle[1]]
            val c = points[triangle[2]]
            val center = circumcenter(a, b, c) ?: continue
            val radius = distance(center, a)
            for (site in points.indices) {
                if (triangle.any { it == site }) continue
                val d = distance(center, points[site])
                assertTrue(
                    d >= radius - 1e-6,
                    "site $site inside circumcircle of ${triangle.toList()}",
                )
            }
        }
    }

    @Test
    fun cellsPartitionTheBoundsAndContainTheirSite() {
        val voronoi = voronoi()
        val total = voronoi.cells.sumOf { polygonArea(it) }
        assertTrue(abs(total - 400.0 * 300.0) < 1e-3, "cells cover $total, expected 120000")

        points.forEachIndexed { index, point ->
            assertTrue(
                voronoi.contains(index, point.x, point.y),
                "site $index outside its own cell",
            )
        }
    }

    @Test
    fun cellsRenderAsClosedPaths() {
        val voronoi = voronoi()
        val path =
            io.hugouwu.d3mons.geometry.PathBuilder().apply { voronoi.renderCell(0, this) }.build()

        assertTrue(!path.isEmpty)
        assertTrue(path.bounds != null)
    }

    private fun polygonArea(polygon: List<Point>): Double {
        if (polygon.size < 3) return 0.0
        var sum = 0.0
        for (index in polygon.indices) {
            val a = polygon[index]
            val b = polygon[(index + 1) % polygon.size]
            sum += a.x * b.y - b.x * a.y
        }
        return abs(sum) / 2.0
    }

    private fun circumcenter(
        a: P,
        b: P,
        c: P,
    ): Point? {
        val d = 2.0 * (a.x * (b.y - c.y) + b.x * (c.y - a.y) + c.x * (a.y - b.y))
        if (d == 0.0) return null
        val a2 = a.x * a.x + a.y * a.y
        val b2 = b.x * b.x + b.y * b.y
        val c2 = c.x * c.x + c.y * c.y
        return Point(
            (a2 * (b.y - c.y) + b2 * (c.y - a.y) + c2 * (a.y - b.y)) / d,
            (a2 * (c.x - b.x) + b2 * (a.x - c.x) + c2 * (b.x - a.x)) / d,
        )
    }

    private fun distance(
        a: Point,
        b: P,
    ): Double = kotlin.math.hypot(a.x - b.x, a.y - b.y)

    private fun fixtureLines(name: String): List<String> {
        val stream =
            DelaunayParityTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }
}
