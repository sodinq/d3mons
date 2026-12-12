package io.hugouwu.d3mons.chord

import io.hugouwu.d3mons.geometry.Path
import io.hugouwu.d3mons.geometry.PathBuilder
import io.hugouwu.d3mons.geometry.PathSink
import io.hugouwu.d3mons.geometry.arc
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private const val TAU: Double = PI * 2.0
private const val HALF_PI: Double = PI / 2.0
private const val EPSILON: Double = 1e-12

/** One end of a chord: which group, which angular slice, and its weight. */
public data class ChordArc(
    public val index: Int,
    public val startAngle: Double,
    public val endAngle: Double,
    public val value: Double,
)

/** A whole group's angular span. */
public data class ChordGroup(
    public val index: Int,
    public val startAngle: Double,
    public val endAngle: Double,
    public val value: Double,
)

/** A chord between two groups. Source and target may be the same arc for self-links. */
public data class ChordLink(
    public val source: ChordArc,
    public val target: ChordArc,
)

public data class ChordLayout(
    public val groups: List<ChordGroup>,
    public val chords: List<ChordLink>,
)

/**
 * A chord diagram layout, d3-chord's `chord()` for an undirected matrix.
 *
 * Angles run clockwise from twelve o'clock, matching [io.hugouwu.d3mons.shape.Pie] and d3.
 */
public class Chord
internal constructor(
    public val padAngle: Double = 0.0,
    public val transpose: Boolean = false,
    public val sortGroups: Comparator<Double>? = null,
    public val sortSubgroups: Comparator<Double>? = null,
    public val sortChords: Comparator<ChordLink>? = null,
) {
    public fun padAngle(angle: Double): Chord =
        Chord(max(0.0, angle), transpose, sortGroups, sortSubgroups, sortChords)

    public fun transpose(transpose: Boolean): Chord =
        Chord(padAngle, transpose, sortGroups, sortSubgroups, sortChords)

    public fun sortGroups(comparator: Comparator<Double>?): Chord =
        Chord(padAngle, transpose, comparator, sortSubgroups, sortChords)

    public fun sortSubgroups(comparator: Comparator<Double>?): Chord =
        Chord(padAngle, transpose, sortGroups, comparator, sortChords)

    public fun sortChords(comparator: Comparator<ChordLink>?): Chord =
        Chord(padAngle, transpose, sortGroups, sortSubgroups, comparator)

    public fun layout(matrix: List<List<Double>>): ChordLayout {
        val n = matrix.size
        if (n == 0) return ChordLayout(emptyList(), emptyList())

        val values =
            DoubleArray(n * n) { position ->
                val row = position / n
                val column = position % n
                if (transpose) matrix[column][row] else matrix[row][column]
            }

        val groupSums = DoubleArray(n)
        var total = 0.0
        for (row in 0 until n) {
            var sum = 0.0
            for (column in 0 until n) sum += values[row * n + column]
            groupSums[row] = sum
            total += sum
        }
        val scale = if (total != 0.0) max(0.0, TAU - padAngle * n) / total else 0.0
        val pad = if (scale != 0.0) padAngle else TAU / n

        val pairs = arrayOfNulls<Pair>(n * n)
        val groups = arrayOfNulls<ChordGroup>(n)
        val order = (0 until n).toMutableList()
        sortGroups?.let { comparator ->
            order.sortWith { a, b -> comparator.compare(groupSums[a], groupSums[b]) }
        }

        var cursor = 0.0
        for (index in order) {
            val start = cursor
            val subgroups =
                (0 until n)
                    .filter { column ->
                        values[index * n + column] != 0.0 || values[column * n + index] != 0.0
                    }
                    .toMutableList()
            sortSubgroups?.let { comparator ->
                subgroups.sortWith { a, b ->
                    comparator.compare(values[index * n + a], values[index * n + b])
                }
            }

            for (column in subgroups) {
                val value = values[index * n + column]
                val end = cursor + value * scale
                if (index < column) {
                    val pair =
                        pairs[index * n + column] ?: Pair().also { pairs[index * n + column] = it }
                    pair.source = ChordArc(index, cursor, end, value)
                } else {
                    val pair =
                        pairs[column * n + index] ?: Pair().also { pairs[column * n + index] = it }
                    pair.target = ChordArc(index, cursor, end, value)
                    if (index == column) pair.source = pair.target
                }
                cursor = end

                val pair =
                    if (index < column) pairs[index * n + column] else pairs[column * n + index]
                if (pair != null) {
                    val source = pair.source
                    val target = pair.target
                    if (source != null && target != null && source.value < target.value) {
                        pair.source = target
                        pair.target = source
                    }
                }
            }
            groups[index] = ChordGroup(index, start, cursor, groupSums[index])
            cursor += pad
        }

        val chords =
            pairs.filterNotNull().mapNotNull { pair ->
                pair.source?.let { source ->
                    pair.target?.let { target -> ChordLink(source, target) }
                }
            }
        val sorted = if (sortChords != null) chords.sortedWith(sortChords) else chords
        return ChordLayout(groups.map { it!! }, sorted)
    }

    private class Pair {
        var source: ChordArc? = null
        var target: ChordArc? = null
    }
}

public fun chords(): Chord = Chord()

/** Ribbon shapes for chords: the band between one arc and another. */
public object Ribbons {
    /** Builds the ribbon for [link] into [sink]. */
    public fun sink(
        sink: PathSink,
        link: ChordLink,
        sourceRadius: Double,
        targetRadius: Double = sourceRadius,
        padAngle: Double = 0.0,
    ) {
        var sourceStart = link.source.startAngle - HALF_PI
        var sourceEnd = link.source.endAngle - HALF_PI
        var targetStart = link.target.startAngle - HALF_PI
        var targetEnd = link.target.endAngle - HALF_PI
        val halfPad = padAngle / 2.0

        if (halfPad > EPSILON) {
            if (abs(sourceEnd - sourceStart) > halfPad * 2.0 + EPSILON) {
                if (sourceEnd > sourceStart) {
                    sourceStart += halfPad
                    sourceEnd -= halfPad
                } else {
                    sourceStart -= halfPad
                    sourceEnd += halfPad
                }
            } else {
                sourceStart = (sourceStart + sourceEnd) / 2.0
                sourceEnd = sourceStart
            }
            if (abs(targetEnd - targetStart) > halfPad * 2.0 + EPSILON) {
                if (targetEnd > targetStart) {
                    targetStart += halfPad
                    targetEnd -= halfPad
                } else {
                    targetStart -= halfPad
                    targetEnd += halfPad
                }
            } else {
                targetStart = (targetStart + targetEnd) / 2.0
                targetEnd = targetStart
            }
        }

        sink.moveTo(sourceRadius * cos(sourceStart), sourceRadius * sin(sourceStart))
        sink.arc(0.0, 0.0, sourceRadius, sourceStart, sourceEnd)
        if (sourceStart != targetStart || sourceEnd != targetEnd) {
            sink.quadTo(0.0, 0.0, targetRadius * cos(targetStart), targetRadius * sin(targetStart))
            sink.arc(0.0, 0.0, targetRadius, targetStart, targetEnd)
        }
        sink.quadTo(0.0, 0.0, sourceRadius * cos(sourceStart), sourceRadius * sin(sourceStart))
        sink.close()
    }

    /** Convenience wrapper returning an immutable path. */
    public fun path(
        link: ChordLink,
        sourceRadius: Double,
        targetRadius: Double = sourceRadius,
        padAngle: Double = 0.0,
    ): Path {
        val builder = PathBuilder()
        sink(builder, link, sourceRadius, targetRadius, padAngle)
        return builder.build()
    }
}
