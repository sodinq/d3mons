package io.hugouwu.d3mons.quadtree

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class QuadtreeTest {
    private data class P(val x: Double, val y: Double)

    private val points =
        listOf(
            P(0.0, 0.0),
            P(1.0, 1.0),
            P(0.5, 0.5),
            P(0.25, 0.75),
            P(2.0, 0.3),
            P(-1.0, -1.0),
            P(3.0, 3.0),
            P(1.5, 2.5),
            P(-2.0, 1.0),
            P(0.1, 0.9),
            P(1.9, 0.2),
            P(2.5, 1.5),
        )

    private fun tree(): Quadtree<P> = quadtree(points, { it.x }, { it.y })

    @Test
    fun matchesD3ExtentSizeAndFind() {
        val failures = mutableListOf<String>()
        var cases = 0

        fixtureLines("parity/quadtree.tsv").forEach { line ->
            val parts = line.split('\t')
            cases++
            when (parts[0]) {
                "extent" -> {
                    val expected = parts[1].split(',').map { it.toDouble() }
                    val extent = tree().extent() ?: error("no extent")
                    val actual = listOf(extent.left, extent.top, extent.right, extent.bottom)
                    for (index in 0..3) {
                        if (abs(expected[index] - actual[index]) > 1e-12) {
                            failures += "extent: expected $expected, was $actual"
                            break
                        }
                    }
                }
                "size" -> assertEquals(parts[1].toInt(), tree().size())
                "find" ->
                    assertPointEquals(
                        parts[3],
                        tree().find(parts[1].toDouble(), parts[2].toDouble()),
                        failures,
                    )
                "find-radius" ->
                    assertPointEquals(
                        parts[4],
                        tree().find(parts[1].toDouble(), parts[2].toDouble(), parts[3].toDouble()),
                        failures,
                    )
            }
        }

        assertTrue(cases >= 8, "parity fixtures not found (cases=$cases)")
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test
    fun coincidentPointsFormAChain() {
        val duplicates = listOf(P(1.0, 1.0), P(1.0, 1.0), P(1.0, 1.0))

        val tree = quadtree(duplicates, { it.x }, { it.y })

        assertEquals(3, tree.size())
        assertEquals(3, tree.data().size)
    }

    @Test
    fun visitCanPruneSubtrees() {
        var leaves = 0
        tree().visit { node, _, _, _, _ ->
            if (node.isLeaf) leaves++
            false
        }

        var rootOnly = 0
        tree().visit { _, _, _, _, _ ->
            rootOnly++
            true
        }

        assertEquals(1, rootOnly)
        assertTrue(leaves > 1, "expected leaves to be visited")
    }

    @Test
    fun visitAfterRunsChildrenBeforeParents() {
        val order = mutableListOf<Boolean>()
        val tree = tree()
        val root = tree.root()
        tree.visitAfter { node, _, _, _, _ ->
            order += node === root
            false
        }

        assertTrue(order.first() == false, "first visitAfter callback should be a descendant")
        assertTrue(order.last() == true, "root should arrive last")
    }

    @Test
    fun coveredExtentContainsEveryPoint() {
        val extent = tree().extent() ?: error("no extent")

        points.forEach { point ->
            assertTrue(point.x in extent.left..extent.right && point.y in extent.top..extent.bottom)
        }
    }

    @Test
    fun findRespectsRadius() {
        val tree = tree()

        assertNotNull(tree.find(0.4, 0.4))
        assertEquals(null, tree.find(0.4, 0.4, 0.01))
    }

    private fun assertPointEquals(
        expected: String,
        found: P?,
        failures: MutableList<String>,
    ) {
        val actual = if (found == null) "" else "${found.x},${found.y}"
        if (expected.isEmpty() && actual.isEmpty()) return
        if (expected.isEmpty() != actual.isEmpty()) {
            failures += "find: expected <$expected>, was <$actual>"
            return
        }
        val wanted = expected.split(',')
        val got = actual.split(',')
        if (
            abs(wanted[0].toDouble() - got[0].toDouble()) > 1e-12 ||
                abs(wanted[1].toDouble() - got[1].toDouble()) > 1e-12
        ) {
            failures += "find: expected <$expected>, was <$actual>"
        }
    }

    private fun fixtureLines(name: String): List<String> {
        val stream =
            QuadtreeTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }
}
