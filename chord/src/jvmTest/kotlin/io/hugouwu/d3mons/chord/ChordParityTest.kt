package io.hugouwu.d3mons.chord

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class ChordParityTest {
    private val matrix =
        listOf(
            listOf(11975.0, 5871.0, 8916.0, 2868.0),
            listOf(1951.0, 10048.0, 2060.0, 6171.0),
            listOf(8010.0, 16145.0, 8090.0, 8045.0),
            listOf(1013.0, 990.0, 9404.0, 6907.0),
        )

    @Test
    fun matchesD3Angles() {
        val failures = mutableListOf<String>()
        var cases = 0
        var linkIndex = 0
        var currentPad = Double.NaN

        fixtureLines("parity/chord.tsv").forEach { line ->
            val parts = line.split('\t')
            val pad = parts[1].toDouble()
            if (pad != currentPad) {
                currentPad = pad
                linkIndex = 0
            }
            val layout = chords().padAngle(pad).layout(matrix)
            cases++
            when (parts[0]) {
                "group" -> {
                    val group = layout.groups[parts[2].toInt()]
                    val expected = parts[3].split(',').map { it.toDouble() }
                    val actual = listOf(group.startAngle, group.endAngle, group.value)
                    for (index in 0..2) {
                        if (abs(expected[index] - actual[index]) > 1e-12) {
                            failures +=
                                "group ${parts[2]} (pad=$pad): expected $expected, was $actual"
                            break
                        }
                    }
                }
                "link" -> {
                    val index = linkIndex++
                    val link = layout.chords.getOrNull(index)
                    if (link == null) {
                        failures += "missing chord $index"
                    } else {
                        val source = parts[2].split(',').map { it.toDouble() }
                        val target = parts[3].split(',').map { it.toDouble() }
                        val actual =
                            listOf(
                                link.source.index.toDouble(),
                                link.source.startAngle,
                                link.source.endAngle,
                                link.source.value,
                                link.target.index.toDouble(),
                                link.target.startAngle,
                                link.target.endAngle,
                                link.target.value,
                            )
                        val expected = source + target
                        for (position in expected.indices) {
                            if (abs(expected[position] - actual[position]) > 1e-12) {
                                failures +=
                                    "chord $index (pad=$pad): expected $expected, was $actual"
                                break
                            }
                        }
                    }
                }
            }
        }

        assertTrue(cases >= 20, "parity fixtures not found (cases=$cases)")
        assertTrue(
            failures.isEmpty(),
            "${failures.size} mismatches:\n" + failures.take(12).joinToString("\n"),
        )
    }

    @Test
    fun ribbonsStayInsideTheirRadii() {
        val layout = chords().padAngle(0.02).layout(matrix)
        val ribbon =
            Ribbons.path(
                layout.chords.first(),
                sourceRadius = 100.0,
                targetRadius = 80.0,
                padAngle = 0.02,
            )
        val bounds = ribbon.bounds ?: error("empty ribbon")

        assertTrue(bounds.width <= 200.0 + 1e-6 && bounds.height <= 200.0 + 1e-6)
        assertTrue(!ribbon.isEmpty)
    }

    @Test
    fun emptyMatrixHasNoChords() {
        val layout = chords().layout(listOf(listOf(0.0, 0.0), listOf(0.0, 0.0)))

        assertTrue(layout.chords.isEmpty())
        assertTrue(layout.groups.all { it.value == 0.0 })
    }

    private fun fixtureLines(name: String): List<String> {
        val stream =
            ChordParityTest::class.java.getResourceAsStream("/$name")
                ?: error("missing fixture: $name")
        return stream.bufferedReader(Charsets.UTF_8).readLines().filter {
            it.isNotBlank() && !it.startsWith("#")
        }
    }
}
