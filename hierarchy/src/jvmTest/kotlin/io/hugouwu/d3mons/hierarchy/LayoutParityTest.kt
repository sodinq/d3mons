package io.hugouwu.d3mons.hierarchy

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LayoutParityTest {
    private data class Item(
        val name: String,
        val value: Double = 0.0,
        val children: List<Item> = emptyList(),
    )

    private val data =
        Item(
            name = "root",
            children =
                listOf(
                    Item("A", children = listOf(Item("A1", 4.0), Item("A2", 2.0), Item("A3", 1.0))),
                    Item("B", children = listOf(Item("B1", 3.0), Item("B2", 2.0), Item("B3", 3.0))),
                    Item("C", children = listOf(Item("C1", 5.0), Item("C2", 1.0), Item("C3", 2.0))),
                ),
        )

    private fun baseTree(): Hierarchy<Item> =
        hierarchy(data) { it.children.ifEmpty { null } }.sum { it.value }

    private fun pathOf(node: Hierarchy<Item>): String {
        val parts = mutableListOf<String>()
        var current: Hierarchy<Item>? = node
        while (current?.parent != null) {
            parts.add(0, current.data.name)
            current = current.parent
        }
        return parts.joinToString("/")
    }

    @Test
    fun matchesD3TreeClusterPartitionAndStratify() {
        val failures = mutableListOf<String>()
        var cases = 0

        fixtureLines("parity/layouts.tsv").forEach { line ->
            val parts = line.split('\t')
            cases++
            when (parts[0]) {
                "nodexy" -> {
                    val root = baseTree()
                    when (parts[1]) {
                        "tree" -> tree<Item>().size(400.0, 300.0).layout(root)
                        "cluster" -> cluster<Item>().size(400.0, 300.0).layout(root)
                        else -> error("unknown layout ${parts[1]}")
                    }
                    val node = root.descendants().first { pathOf(it) == parts[2] }
                    val expected = parts[3].split(',').map { it.toDouble() }
                    val actual = listOf(node.x, node.y)
                    if (
                        abs(expected[0] - actual[0]) > 1e-9 || abs(expected[1] - actual[1]) > 1e-9
                    ) {
                        failures += "${parts[1]} ${parts[2]}: expected $expected, was $actual"
                    }
                }
                "partition" -> {
                    val root = baseTree()
                    partition<Item>().size(400.0, 300.0).padding(2.0).round(true).layout(root)
                    val node = root.descendants().first { pathOf(it) == parts[1] }
                    val expected = parts[2].split(',').map { it.toDouble() }
                    val actual = listOf(node.x0, node.y0, node.x1, node.y1)
                    for (index in 0..3) {
                        if (abs(expected[index] - actual[index]) > 1e-9) {
                            failures += "partition ${parts[1]}: expected $expected, was $actual"
                            break
                        }
                    }
                }
                "pack" -> {
                    val root = baseTree()
                    pack<Item>().size(400.0, 300.0).padding { 4.0 }.layout(root)
                    val node = root.descendants().first { pathOf(it) == parts[1] }
                    val expected = parts[2].split(',').map { it.toDouble() }
                    val actual = listOf(node.x, node.y, node.r)
                    for (index in 0..2) {
                        if (abs(expected[index] - actual[index]) > 1e-9) {
                            failures +=
                                "pack " + parts[1] + ": expected " + expected + ", was " + actual
                            break
                        }
                    }
                }
                "stratify" -> {
                    val root = stratify(STRATIFY_ROWS, { it.id }, { it.parentId })
                    val node = root.descendants().first { pathOfStratified(it) == parts[1] }
                    if (node.depth != parts[2].toInt() || node.height != parts[3].toInt()) {
                        failures +=
                            "stratify ${parts[1]}: expected depth ${parts[2]} height ${parts[3]}, " +
                                "was ${node.depth} ${node.height}"
                    }
                }
            }
        }

        assertTrue(cases >= 30, "parity fixtures not found (cases=$cases)")
        assertTrue(
            failures.isEmpty(),
            "${failures.size} mismatches:\n" + failures.take(15).joinToString("\n"),
        )
    }

    @Test
    fun stratifyRejectsBrokenTables() {
        assertFailsWith<IllegalArgumentException> {
            stratify(listOf(Row("a", "missing")), { it.id }, { it.parentId })
        }
        assertFailsWith<IllegalArgumentException> {
            stratify(listOf(Row("a", ""), Row("b", "")), { it.id }, { it.parentId })
        }
        assertFailsWith<IllegalArgumentException> {
            stratify(
                listOf(Row("a", ""), Row("b", "a"), Row("c", "b"), Row("a", "c")),
                { it.id },
                { it.parentId },
            )
        }
    }

    private data class Row(val id: String, val parentId: String)

    private fun pathOfStratified(node: Hierarchy<Row>): String {
        val parts = mutableListOf<String>()
        var current: Hierarchy<Row>? = node
        while (current?.parent != null) {
            parts.add(0, current.data.id)
            current = current.parent
        }
        return parts.joinToString("/")
    }

    private fun fixtureLines(name: String): List<String> {
        val stream =
            LayoutParityTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }

    private companion object {
        val STRATIFY_ROWS =
            listOf(
                Row("a", ""),
                Row("b", "a"),
                Row("c", "a"),
                Row("d", "b"),
                Row("e", "c"),
            )
    }
}
