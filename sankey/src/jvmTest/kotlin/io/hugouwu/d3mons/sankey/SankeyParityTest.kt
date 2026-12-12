package io.hugouwu.d3mons.sankey

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** d3-sankey on a five-node graph: node rectangles and link centre lines. */
class SankeyParityTest {
    private val names = listOf("A", "B", "C", "D", "E")
    private val links =
        listOf(
            0 to 1,
            0 to 2,
            1 to 3,
            1 to 4,
            2 to 3,
            2 to 4,
        )
    private val values = listOf(10.0, 5.0, 8.0, 2.0, 1.0, 4.0)

    private fun graph(): SankeyGraph<String> =
        sankey<String>().size(400.0, 300.0).nodeWidth(20.0).nodePadding(12.0).iterations(6).layout(
            names,
            links,
        ) {
            values[it]
        }

    @Test
    fun matchesD3NodeAndLinkGeometry() {
        val graph = graph()
        val failures = mutableListOf<String>()
        var cases = 0

        fixtureLines("parity/sankey.tsv").forEach { line ->
            val parts = line.split('\t')
            val expected = parts[2].split(',').map { it.toDouble() }
            cases++
            when (parts[0]) {
                "node" -> {
                    val node = graph.nodes[parts[1].toInt()]
                    val actual = listOf(node.x0, node.y0, node.x1, node.y1, node.value)
                    for (index in expected.indices) {
                        if (abs(expected[index] - actual[index]) > 1e-9) {
                            failures += "node ${parts[1]}: expected $expected, was $actual"
                            break
                        }
                    }
                }
                "link" -> {
                    val link = graph.links[parts[1].toInt()]
                    val actual = listOf(link.y0, link.y1, link.width)
                    for (index in expected.indices) {
                        if (abs(expected[index] - actual[index]) > 1e-9) {
                            failures += "link ${parts[1]}: expected $expected, was $actual"
                            break
                        }
                    }
                }
            }
        }

        assertTrue(cases >= 10, "parity fixtures not found (cases=$cases)")
        assertTrue(
            failures.isEmpty(),
            "${failures.size} mismatches:\n" + failures.joinToString("\n"),
        )
    }

    @Test
    fun nodesStayInsideTheCanvas() {
        val graph = graph()

        for (node in graph.nodes) {
            assertTrue(
                node.y0 >= -1e-6 && node.y1 <= 300.0 + 1e-6,
                "node ${node.index} outside: ${node.y0}..${node.y1}",
            )
            assertTrue(node.x0 >= 0.0 && node.x1 <= 400.0)
        }
    }

    @Test
    fun circularLinksAreRejected() {
        val thrown = runCatching {
            sankey<String>().size(400.0, 300.0).layout(listOf("A", "B"), listOf(0 to 1, 1 to 0)) {
                1.0
            }
        }
            .exceptionOrNull()

        assertTrue(thrown is IllegalArgumentException, "expected a cycle error, got $thrown")
    }

    private fun fixtureLines(name: String): List<String> {
        val stream =
            SankeyParityTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }
}
