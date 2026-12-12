package io.hugouwu.d3mons.sankey

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Where nodes sit within their column. */
public enum class SankeyAlign {
    Justify,
    Left,
    Right,
    Center,
}

/** A laid-out node: geometry plus the links that touch it. */
public class SankeyNode<T>
internal constructor(
    public val data: T,
) {
    public var index: Int = 0
    public var depth: Int = 0
    public var height: Int = 0
    public var layer: Int = 0

    public var x0: Double = 0.0
    public var y0: Double = 0.0
    public var x1: Double = 0.0
    public var y1: Double = 0.0

    public var value: Double = 0.0

    public val sourceLinks: MutableList<SankeyLink<T>> = mutableListOf()
    public val targetLinks: MutableList<SankeyLink<T>> = mutableListOf()
}

/** A laid-out link: `y0`/`y1` are the link's centre line at each end. */
public class SankeyLink<T>
internal constructor(
    public val source: SankeyNode<T>,
    public val target: SankeyNode<T>,
    public val value: Double,
) {
    public var index: Int = 0
    public var width: Double = 0.0
    public var y0: Double = 0.0
    public var y1: Double = 0.0
}

public class SankeyGraph<T>(
    public val nodes: List<SankeyNode<T>>,
    public val links: List<SankeyLink<T>>,
)

/**
 * A Sankey layout, d3-sankey's `sankey`: columns by depth, node heights by value, link breadths
 * relaxed over a handful of iterations.
 *
 * Links are passed as `(sourceIndex, targetIndex)` pairs plus values, so no reflection and no id
 * strings.
 */
public class SankeyLayout<T>
internal constructor(
    public val width: Double,
    public val height: Double,
    public val nodeWidth: Double,
    public val nodePadding: Double,
    public val align: SankeyAlign,
    public val iterations: Int,
    public val nodeSort: Comparator<SankeyNode<T>>?,
    public val linkSort: Comparator<SankeyLink<T>>?,
) {
    public fun size(
        width: Double,
        height: Double,
    ): SankeyLayout<T> =
        SankeyLayout(width, height, nodeWidth, nodePadding, align, iterations, nodeSort, linkSort)

    public fun nodeWidth(width: Double): SankeyLayout<T> =
        SankeyLayout(this.width, height, width, nodePadding, align, iterations, nodeSort, linkSort)

    public fun nodePadding(padding: Double): SankeyLayout<T> =
        SankeyLayout(width, height, nodeWidth, padding, align, iterations, nodeSort, linkSort)

    public fun align(align: SankeyAlign): SankeyLayout<T> =
        SankeyLayout(width, height, nodeWidth, nodePadding, align, iterations, nodeSort, linkSort)

    public fun iterations(iterations: Int): SankeyLayout<T> =
        SankeyLayout(width, height, nodeWidth, nodePadding, align, iterations, nodeSort, linkSort)

    public fun nodeSort(sort: Comparator<SankeyNode<T>>?): SankeyLayout<T> =
        SankeyLayout(width, height, nodeWidth, nodePadding, align, iterations, sort, linkSort)

    public fun linkSort(sort: Comparator<SankeyLink<T>>?): SankeyLayout<T> =
        SankeyLayout(width, height, nodeWidth, nodePadding, align, iterations, nodeSort, sort)

    /** Lays the graph out in place; the returned graph holds the same mutable nodes and links. */
    public fun layout(
        data: List<T>,
        links: List<Pair<Int, Int>>,
        value: (Int) -> Double,
    ): SankeyGraph<T> {
        val nodes = data.map { SankeyNode(it) }
        nodes.forEachIndexed { index, node -> node.index = index }

        val sankeyLinks = links.mapIndexed { index, (sourceIndex, targetIndex) ->
            require(sourceIndex in nodes.indices && targetIndex in nodes.indices) {
                "link $index refers to a missing node: ($sourceIndex -> $targetIndex)"
            }
            SankeyLink(nodes[sourceIndex], nodes[targetIndex], value(index)).also { link ->
                link.index = index
                nodes[sourceIndex].sourceLinks += link
                nodes[targetIndex].targetLinks += link
            }
        }
        linkSort?.let { sort ->
            for (node in nodes) {
                node.sourceLinks.sortWith(sort)
                node.targetLinks.sortWith(sort)
            }
        }

        for (node in nodes) {
            node.value =
                max(node.sourceLinks.sumOf { it.value }, node.targetLinks.sumOf { it.value })
        }

        computeDepths(nodes)
        computeHeights(nodes)

        val columns = computeLayers(nodes)
        var padding = min(nodePadding, height / max(1, (columns.maxOfOrNull { it.size } ?: 1) - 1))
        initializeBreadths(columns, padding)
        for (iteration in 0 until iterations) {
            val alpha = 0.99.pow(iteration)
            val beta = max(1.0 - alpha, (iteration + 1).toDouble() / iterations)
            relaxRightToLeft(columns, alpha, beta, padding)
            relaxLeftToRight(columns, alpha, beta, padding)
        }
        computeLinkBreadths(nodes)
        return SankeyGraph(nodes, sankeyLinks)
    }

    private fun computeDepths(nodes: List<SankeyNode<T>>) {
        val n = nodes.size
        var current: MutableSet<SankeyNode<T>> = nodes.toMutableSet()
        var next: MutableSet<SankeyNode<T>> = linkedSetOf()
        var depth = 0
        while (current.isNotEmpty()) {
            for (node in current) {
                node.depth = depth
                for (link in node.sourceLinks) next += link.target
            }
            depth++
            require(depth <= n + 1) { "circular link" }
            current = next
            next = linkedSetOf()
        }
    }

    private fun computeHeights(nodes: List<SankeyNode<T>>) {
        val n = nodes.size
        var current: MutableSet<SankeyNode<T>> = nodes.toMutableSet()
        var next: MutableSet<SankeyNode<T>> = linkedSetOf()
        var height = 0
        while (current.isNotEmpty()) {
            for (node in current) {
                node.height = height
                for (link in node.targetLinks) next += link.source
            }
            height++
            require(height <= n + 1) { "circular link" }
            current = next
            next = linkedSetOf()
        }
    }

    private fun computeLayers(nodes: List<SankeyNode<T>>): List<MutableList<SankeyNode<T>>> {
        val count = (nodes.maxOfOrNull { it.depth } ?: 0) + 1
        require(count > 1) { "sankey needs at least two columns" }
        val kx = (width - nodeWidth) / (count - 1)
        val columns = List(count) { mutableListOf<SankeyNode<T>>() }
        for (node in nodes) {
            val layer = floor(alignFor(node, count)).toInt().coerceIn(0, count - 1)
            node.layer = layer
            node.x0 = layer * kx
            node.x1 = node.x0 + nodeWidth
            columns[layer] += node
        }
        nodeSort?.let { sort -> columns.forEach { it.sortWith(sort) } }
        return columns
    }

    private fun alignFor(
        node: SankeyNode<T>,
        count: Int,
    ): Double =
        when (align) {
            SankeyAlign.Left -> node.depth.toDouble()
            SankeyAlign.Right -> (count - 1 - node.height).toDouble()
            SankeyAlign.Justify ->
                if (node.sourceLinks.isNotEmpty()) node.depth.toDouble() else (count - 1).toDouble()
            SankeyAlign.Center ->
                when {
                    node.targetLinks.isNotEmpty() -> node.depth.toDouble()
                    node.sourceLinks.isNotEmpty() -> {
                        val targetDepth = node.sourceLinks.minOf { it.target.depth }
                        (targetDepth - 1).toDouble()
                    }
                    else -> 0.0
                }
        }

    private fun initializeBreadths(
        columns: List<MutableList<SankeyNode<T>>>,
        padding: Double,
    ) {
        val ky = columns.minOf { column ->
            if (column.isEmpty()) {
                Double.POSITIVE_INFINITY
            } else {
                (height - (column.size - 1) * padding) / column.sumOf { it.value }
            }
        }
        for (column in columns) {
            var y = 0.0
            for (node in column) {
                node.y0 = y
                node.y1 = y + node.value * ky
                y = node.y1 + padding
                for (link in node.sourceLinks) link.width = link.value * ky
            }
            val offset = (height - y + padding) / (column.size + 1)
            for ((index, node) in column.withIndex()) {
                node.y0 += offset * (index + 1)
                node.y1 += offset * (index + 1)
            }
            reorderLinks(column)
        }
    }

    private fun relaxLeftToRight(
        columns: List<MutableList<SankeyNode<T>>>,
        alpha: Double,
        beta: Double,
        padding: Double,
    ) {
        for (index in 1 until columns.size) {
            val column = columns[index]
            for (target in column) {
                var y = 0.0
                var weight = 0.0
                for (link in target.targetLinks) {
                    val v = link.value * (target.layer - link.source.layer)
                    y += targetTop(link.source, target, padding) * v
                    weight += v
                }
                if (!(weight > 0.0)) continue
                val dy = (y / weight - target.y0) * alpha
                target.y0 += dy
                target.y1 += dy
                reorderNodeLinks(target)
            }
            if (nodeSort == null) column.sortBy { it.y0 }
            resolveCollisions(column, beta, padding)
        }
    }

    private fun relaxRightToLeft(
        columns: List<MutableList<SankeyNode<T>>>,
        alpha: Double,
        beta: Double,
        padding: Double,
    ) {
        for (index in columns.size - 2 downTo 0) {
            val column = columns[index]
            for (source in column) {
                var y = 0.0
                var weight = 0.0
                for (link in source.sourceLinks) {
                    val v = link.value * (link.target.layer - source.layer)
                    y += sourceTop(source, link.target, padding) * v
                    weight += v
                }
                if (!(weight > 0.0)) continue
                val dy = (y / weight - source.y0) * alpha
                source.y0 += dy
                source.y1 += dy
                reorderNodeLinks(source)
            }
            if (nodeSort == null) column.sortBy { it.y0 }
            resolveCollisions(column, beta, padding)
        }
    }

    private fun resolveCollisions(
        nodes: MutableList<SankeyNode<T>>,
        alpha: Double,
        padding: Double,
    ) {
        if (nodes.isEmpty()) return
        val middle = nodes.size / 2
        val subject = nodes[middle]
        resolveBottomToTop(nodes, subject.y0 - padding, middle - 1, alpha, padding)
        resolveTopToBottom(nodes, subject.y1 + padding, middle + 1, alpha, padding)
        resolveBottomToTop(nodes, height, nodes.size - 1, alpha, padding)
        resolveTopToBottom(nodes, 0.0, 0, alpha, padding)
    }

    private fun resolveTopToBottom(
        nodes: List<SankeyNode<T>>,
        start: Double,
        from: Int,
        alpha: Double,
        padding: Double,
    ) {
        var y = start
        for (index in from until nodes.size) {
            val node = nodes[index]
            val dy = (y - node.y0) * alpha
            if (dy > 1e-6) {
                node.y0 += dy
                node.y1 += dy
            }
            y = node.y1 + padding
        }
    }

    private fun resolveBottomToTop(
        nodes: List<SankeyNode<T>>,
        start: Double,
        from: Int,
        alpha: Double,
        padding: Double,
    ) {
        var y = start
        for (index in from downTo 0) {
            val node = nodes[index]
            val dy = (node.y1 - y) * alpha
            if (dy > 1e-6) {
                node.y0 -= dy
                node.y1 -= dy
            }
            y = node.y0 - padding
        }
    }

    private fun reorderNodeLinks(node: SankeyNode<T>) {
        if (linkSort != null) return
        for (link in node.targetLinks) {
            link.source.sourceLinks.sortWith(::compareTargetBreadth)
        }
        for (link in node.sourceLinks) {
            link.target.targetLinks.sortWith(::compareSourceBreadth)
        }
    }

    private fun reorderLinks(nodes: List<SankeyNode<T>>) {
        if (linkSort != null) return
        for (node in nodes) {
            node.sourceLinks.sortWith(::compareTargetBreadth)
            node.targetLinks.sortWith(::compareSourceBreadth)
        }
    }

    private fun compareTargetBreadth(
        a: SankeyLink<T>,
        b: SankeyLink<T>,
    ): Int {
        val byBreadth = a.target.y0.compareTo(b.target.y0)
        return if (byBreadth != 0) byBreadth else a.index.compareTo(b.index)
    }

    private fun compareSourceBreadth(
        a: SankeyLink<T>,
        b: SankeyLink<T>,
    ): Int {
        val byBreadth = a.source.y0.compareTo(b.source.y0)
        return if (byBreadth != 0) byBreadth else a.index.compareTo(b.index)
    }

    private fun targetTop(
        source: SankeyNode<T>,
        target: SankeyNode<T>,
        padding: Double,
    ): Double {
        var y = source.y0 - (source.sourceLinks.size - 1) * padding / 2.0
        for (link in source.sourceLinks) {
            if (link.target === target) break
            y += link.width + padding
        }
        for (link in target.targetLinks) {
            if (link.source === source) break
            y -= link.width
        }
        return y
    }

    private fun sourceTop(
        source: SankeyNode<T>,
        target: SankeyNode<T>,
        padding: Double,
    ): Double {
        var y = target.y0 - (target.targetLinks.size - 1) * padding / 2.0
        for (link in target.targetLinks) {
            if (link.source === source) break
            y += link.width + padding
        }
        for (link in source.sourceLinks) {
            if (link.target === target) break
            y -= link.width
        }
        return y
    }

    private fun computeLinkBreadths(nodes: List<SankeyNode<T>>) {
        for (node in nodes) {
            var y0 = node.y0
            for (link in node.sourceLinks) {
                link.y0 = y0 + link.width / 2.0
                y0 += link.width
            }
            var y1 = node.y0
            for (link in node.targetLinks) {
                link.y1 = y1 + link.width / 2.0
                y1 += link.width
            }
        }
    }
}

public fun <T> sankey(): SankeyLayout<T> =
    SankeyLayout(1.0, 1.0, 24.0, 8.0, SankeyAlign.Justify, 6, null, null)
