package io.hugouwu.d3mons.contour

import io.hugouwu.d3mons.geometry.Point
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * d3's `contourDensity` over 30 points in a 120 x 80 box: bilinear splat, six blur passes, and the
 * coordinate transform back to input space.
 */
class DensityParityTest {
    private val data =
        List(30) { index ->
            Point(((index * 37.7) % 120) + 5, ((index * index * 11.3 + index * 7) % 80) + 5)
        }

    @Test
    fun matchesD3DensityRings() {
        val lines = fixtureLines("parity/density.tsv")
        val expectedPolygons = mutableMapOf<Int, Int>()
        val expectedRings = linkedMapOf<String, String>()
        for (line in lines) {
            val parts = line.split('\t')
            when (parts[0]) {
                "polygons" -> expectedPolygons[parts[1].toInt()] = parts[2].toInt()
                "ring" -> expectedRings[parts[1] + "/" + parts[2] + "/" + parts[3]] = parts[4]
            }
        }

        val density =
            contourDensity<Point>({ it.x }, { it.y })
                .size(120.0, 80.0)
                .cellSize(8)
                .bandwidth(12.0)
                .thresholds(0.0005, 0.0015, 0.0025)

        val failures = mutableListOf<String>()
        for (contour in density(data)) {
            val thresholdIndex = listOf(0.0005, 0.0015, 0.0025).indexOfFirst { it == contour.value }
            if (thresholdIndex < 0) {
                failures += "unexpected threshold ${contour.value}"
                continue
            }
            if (expectedPolygons[thresholdIndex] != contour.polygons.size) {
                failures +=
                    "threshold $thresholdIndex: expected ${expectedPolygons[thresholdIndex]} polygons, was ${contour.polygons.size}"
            }
            contour.polygons.forEachIndexed { index, rings ->
                compare(thresholdIndex, index, 0, rings.exterior, expectedRings, failures)
                rings.holes.forEachIndexed { hole, ring ->
                    compare(thresholdIndex, index, hole + 1, ring, expectedRings, failures)
                }
            }
        }

        assertTrue(expectedRings.isNotEmpty(), "fixture not loaded")
        assertTrue(
            failures.isEmpty(),
            "${failures.size} mismatches:\n" + failures.take(6).joinToString("\n"),
        )
    }

    @Test
    fun defaultsProduceContoursInInputSpace() {
        val contours = contourDensity<Point>({ it.x }, { it.y }).size(240.0, 160.0)(data)

        assertTrue(contours.isNotEmpty(), "no default contours")
        val points = contours.flatMap { contour -> contour.polygons.flatMap { it.exterior } }
        assertTrue(points.isNotEmpty())
        assertTrue(points.all { it.x.isFinite() && it.y.isFinite() })
    }

    @Test
    fun nonPowerOfTwoCellSizeRoundsDown() {
        val density = contourDensity<Point>({ it.x }, { it.y }).cellSize(10)
        assertTrue(density.cellSize == 8, "cellSize was ${density.cellSize}")
    }

    @Test
    fun bandwidthRoundTripsThroughBlurRadius() {
        val density = contourDensity<Point>({ it.x }, { it.y }).bandwidth(12.0)
        assertTrue(
            kotlin.math.abs(density.bandwidth - 12.0) < 1e-12,
            "bandwidth was ${density.bandwidth}",
        )
    }

    private fun compare(
        threshold: Int,
        polygon: Int,
        ring: Int,
        points: List<Point>,
        expected: Map<String, String>,
        failures: MutableList<String>,
    ) {
        val key = "$threshold/$polygon/$ring"
        val wanted =
            expected[key]
                ?: run {
                    failures += "unexpected ring $key"
                    return
                }
        val actual = points.joinToString(";") { format(it.x) + "," + format(it.y) }
        if (actual != wanted)
            failures += "ring $key differs: expected ${wanted.take(80)}, was ${actual.take(80)}"
    }

    private fun format(value: Double): String =
        String.format(Locale.ROOT, "%.9f", if (value == 0.0) 0.0 else value)

    private fun fixtureLines(name: String): List<String> {
        val stream =
            DensityParityTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }
}
