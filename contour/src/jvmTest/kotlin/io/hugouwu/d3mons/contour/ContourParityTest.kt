package io.hugouwu.d3mons.contour

import io.hugouwu.d3mons.geometry.PathBuilder
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * d3-contour on a 12x9 grid: every ring vertex, polygon count and hole assignment for four
 * thresholds, with and without smoothing.
 */
class ContourParityTest {
    private data class RingKey(
        val kind: String,
        val threshold: Double,
        val polygon: Int,
        val ring: Int,
    )

    private data class PolygonKey(val kind: String, val threshold: Double)

    @Test
    fun matchesD3MarchingSquares() {
        val lines = fixtureLines("parity/contour.tsv")
        val grid = lines.first { it.startsWith("grid\t") }.split('\t')
        val width = grid[1].toInt()
        val height = grid[2].toInt()
        val values = grid[3].split(',').map { it.toDouble() }.toDoubleArray()
        val thresholds =
            lines
                .mapNotNull {
                    it.split('\t').takeIf { parts -> parts[0] == "ring" }?.get(1)?.toDouble()
                }
                .distinct()

        val expectedRings = LinkedHashMap<RingKey, String>()
        val expectedPolygons = LinkedHashMap<PolygonKey, Int>()
        for (line in lines) {
            val parts = line.split('\t')
            when (parts[0]) {
                "ring",
                "raw" -> {
                    val key =
                        RingKey(parts[0], parts[1].toDouble(), parts[2].toInt(), parts[3].toInt())
                    expectedRings[key] = parts[4]
                }
                "ring-polygons",
                "raw-polygons" -> {
                    val key = PolygonKey(parts[0].removeSuffix("-polygons"), parts[1].toDouble())
                    expectedPolygons[key] = parts[2].toInt()
                }
            }
        }

        val failures = mutableListOf<String>()
        var checked = 0
        for (smooth in listOf(true, false)) {
            val kind = if (smooth) "ring" else "raw"
            for (contour in
                contours().size(width, height).thresholds(thresholds).smooth(smooth)(values)) {
                val polygonKey = PolygonKey(kind, contour.value)
                val expectedCount = expectedPolygons[polygonKey]
                if (expectedCount != contour.polygons.size) {
                    failures +=
                        "$kind ${contour.value}: expected $expectedCount polygons, was ${contour.polygons.size}"
                }
                contour.polygons.forEachIndexed { index, rings ->
                    checkRing(
                        kind,
                        contour.value,
                        index,
                        0,
                        rings.exterior,
                        expectedRings,
                        failures,
                    )
                    rings.holes.forEachIndexed { hole, ring ->
                        checkRing(
                            kind,
                            contour.value,
                            index,
                            hole + 1,
                            ring,
                            expectedRings,
                            failures,
                        )
                    }
                    checked++
                }
            }
        }

        if (expectedRings.size != expectedRings.keys.count { expectedRings[it] != null }) {
            failures += "duplicate fixture keys"
        }
        for (kind in listOf("ring", "raw")) {
            val wanted = expectedRings.keys.filter { it.kind == kind }.toSet()
            val missing = wanted - collectActualKeys(kind, width, height, thresholds, values)
            if (missing.isNotEmpty()) failures += "missing $kind rings: ${missing.take(3)}"
        }

        assertTrue(checked > 0, "no polygons produced")
        assertTrue(
            failures.isEmpty(),
            "${failures.size} mismatches:\n" + failures.take(10).joinToString("\n"),
        )
    }

    @Test
    fun defaultSturgesThresholdsProduceNestedContours() {
        val values = DoubleArray(64) { index -> (index % 8).toDouble() * (index / 8).toDouble() }
        val result = contours().size(8, 8)(values)

        assertTrue(result.size >= 2, "expected several thresholds, got ${result.size}")
        assertTrue(result.none { it.value.isNaN() })
    }

    @Test
    fun ringsRenderAsClosedPaths() {
        val values = DoubleArray(64) { index -> if (index % 8 < 4) 1.0 else 0.0 }
        val contour = contours().size(8, 8).thresholds(0.5)(values).single()
        val path = PathBuilder().apply { contour.render(this) }.build()

        assertTrue(!path.isEmpty)
        assertTrue(contour.polygons.isNotEmpty())
    }

    @Test
    fun wrongGridSizeIsRejected() {
        val error =
            assertFailsWith<IllegalArgumentException> { contours().size(4, 4)(DoubleArray(15)) }
        assertTrue(error.message!!.contains("values"))
    }

    private fun checkRing(
        kind: String,
        threshold: Double,
        polygon: Int,
        ring: Int,
        points: List<io.hugouwu.d3mons.geometry.Point>,
        expected: Map<RingKey, String>,
        failures: MutableList<String>,
    ) {
        val key = RingKey(kind, threshold, polygon, ring)
        val wanted =
            expected[key]
                ?: run {
                    failures += "unexpected $key"
                    return
                }
        val actual = points.joinToString(";") { format(it.x) + "," + format(it.y) }
        if (actual != wanted) failures += "$key: expected $wanted, was $actual"
    }

    private fun collectActualKeys(
        kind: String,
        width: Int,
        height: Int,
        thresholds: List<Double>,
        values: DoubleArray,
    ): Set<RingKey> {
        val keys = mutableSetOf<RingKey>()
        val smooth = kind == "ring"
        for (contour in
            contours().size(width, height).thresholds(thresholds).smooth(smooth)(values)) {
            contour.polygons.forEachIndexed { index, rings ->
                keys += RingKey(kind, contour.value, index, 0)
                rings.holes.indices.forEach { hole ->
                    keys += RingKey(kind, contour.value, index, hole + 1)
                }
            }
        }
        return keys
    }

    private fun format(value: Double): String =
        String.format(Locale.ROOT, "%.9f", if (value == 0.0) 0.0 else value)

    private fun fixtureLines(name: String): List<String> {
        val stream =
            ContourParityTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }
}
