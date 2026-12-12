package io.hugouwu.d3mons.quadtree

import io.hugouwu.d3mons.geometry.Rect
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * One cell of a [Quadtree]: either a leaf holding data or an internal node with up to four
 * children.
 */
public class QuadtreeNode<T>
internal constructor(
    public val data: T?,
    internal val children: Array<QuadtreeNode<T>?>?,
    internal var next: QuadtreeNode<T>?,
) {
    /**
     * Scratch value for consumers that aggregate over the tree — charge mass, collide radius. The
     * quadtree itself never reads or writes it.
     */
    public var value: Double = 0.0

    /** Aggregated centre written by consumers such as the many-body force. */
    public var centerX: Double = 0.0
    public var centerY: Double = 0.0

    public val isLeaf: Boolean
        get() = children == null

    /** The next coincident point, when several data share one position. */
    public val coincident: QuadtreeNode<T>?
        get() = next

    public fun child(index: Int): QuadtreeNode<T>? = children?.get(index)
}

/** Visits one cell. Return `true` to prune, `false` to keep descending. */
public fun interface QuadtreeVisitor<T> {
    public fun visit(
        node: QuadtreeNode<T>,
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
    ): Boolean
}

/**
 * A quadtree over points: `add`, `cover`, `find`, `visit` and `visitAfter`, following d3-quadtree.
 *
 * The tree is mutable and index-free; consumers that need aggregates write [QuadtreeNode.value].
 */
public class Quadtree<T>
internal constructor(
    public val x: (T) -> Double,
    public val y: (T) -> Double,
) {
    private var rootNode: QuadtreeNode<T>? = null
    private var x0: Double = Double.NaN
    private var y0: Double = Double.NaN
    private var x1: Double = Double.NaN
    private var y1: Double = Double.NaN

    public fun root(): QuadtreeNode<T>? = rootNode

    public fun add(d: T): Quadtree<T> {
        val px = x(d)
        val py = y(d)
        if (!px.isFinite() || !py.isFinite()) return this
        cover(px, py)
        addPoint(px, py, d)
        return this
    }

    public fun addAll(data: Iterable<T>): Quadtree<T> {
        val values = data.toList()
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        val coords = arrayOfNulls<Pair<Double, Double>>(values.size)
        values.forEachIndexed { index, d ->
            val px = x(d)
            val py = y(d)
            if (px.isFinite() && py.isFinite()) {
                coords[index] = px to py
                if (px < minX) minX = px
                if (px > maxX) maxX = px
                if (py < minY) minY = py
                if (py > maxY) maxY = py
            }
        }
        if (minX > maxX || minY > maxY) return this

        cover(minX, minY).cover(maxX, maxY)
        values.forEachIndexed { index, d ->
            val point = coords[index] ?: return@forEachIndexed
            addPoint(point.first, point.second, d)
        }
        return this
    }

    /**
     * Expands the tree so it covers `(x, y)`, doubling and wrapping the root as needed. Flooring
     * the first extent keeps quadrant boundaries stable across doublings.
     */
    public fun cover(
        px: Double,
        py: Double,
    ): Quadtree<T> {
        if (!px.isFinite() || !py.isFinite()) return this
        var left = x0
        var top = y0
        var right = x1
        var bottom = y1

        if (left.isNaN()) {
            left = floor(px)
            top = floor(py)
            right = left + 1.0
            bottom = top + 1.0
        } else {
            var size = right - left
            if (size == 0.0) size = 1.0
            var node = rootNode
            while (left > px || px >= right || top > py || py >= bottom) {
                val quadrant = (if (py < top) 2 else 0) or (if (px < left) 1 else 0)
                val parent = arrayOfNulls<QuadtreeNode<T>>(4)
                parent[quadrant] = node
                node = QuadtreeNode(data = null, children = parent, next = null)
                size *= 2.0
                when (quadrant) {
                    0 -> {
                        right = left + size
                        bottom = top + size
                    }
                    1 -> {
                        left = right - size
                        bottom = top + size
                    }
                    2 -> {
                        right = left + size
                        top = bottom - size
                    }
                    else -> {
                        left = right - size
                        top = bottom - size
                    }
                }
            }
            if (rootNode != null && !rootNode!!.isLeaf) rootNode = node
        }

        x0 = left
        y0 = top
        x1 = right
        y1 = bottom
        return this
    }

    public fun extent(): Rect? = if (x0.isNaN()) null else Rect(x0, y0, x1, y1)

    public fun size(): Int {
        var count = 0
        visit { node, _, _, _, _ ->
            if (node.isLeaf) {
                var current: QuadtreeNode<T>? = node
                while (current != null) {
                    count++
                    current = current.coincident
                }
            }
            false
        }
        return count
    }

    public fun data(): List<T> {
        val values = mutableListOf<T>()
        visit { node, _, _, _, _ ->
            if (node.isLeaf) {
                var current: QuadtreeNode<T>? = node
                while (current != null) {
                    current.data?.let { values += it }
                    current = current.coincident
                }
            }
            false
        }
        return values
    }

    /** Depth-first visit; returning `true` from the callback prunes that subtree. */
    public fun visit(visitor: QuadtreeVisitor<T>): Quadtree<T> {
        val stack = ArrayDeque<Visit<T>>()
        rootNode?.let { stack.addLast(Visit(it, x0, y0, x1, y1)) }
        while (stack.isNotEmpty()) {
            val entry = stack.removeLast()
            val node = entry.node ?: continue
            if (!visitor.visit(node, entry.x0, entry.y0, entry.x1, entry.y1) && !node.isLeaf) {
                val xm = (entry.x0 + entry.x1) / 2.0
                val ym = (entry.y0 + entry.y1) / 2.0
                node.child(3)?.let { stack.addLast(Visit(it, xm, ym, entry.x1, entry.y1)) }
                node.child(2)?.let { stack.addLast(Visit(it, entry.x0, ym, xm, entry.y1)) }
                node.child(1)?.let { stack.addLast(Visit(it, xm, entry.y0, entry.x1, ym)) }
                node.child(0)?.let { stack.addLast(Visit(it, entry.x0, entry.y0, xm, ym)) }
            }
        }
        return this
    }

    /** Post-order visit: children before their parent, so aggregates can be assembled upward. */
    public fun visitAfter(visitor: QuadtreeVisitor<T>): Quadtree<T> {
        val pending = ArrayDeque<Visit<T>>()
        val order = mutableListOf<Visit<T>>()
        rootNode?.let { pending.addLast(Visit(it, x0, y0, x1, y1)) }
        while (pending.isNotEmpty()) {
            val entry = pending.removeLast()
            val node = entry.node ?: continue
            if (!node.isLeaf) {
                val xm = (entry.x0 + entry.x1) / 2.0
                val ym = (entry.y0 + entry.y1) / 2.0
                node.child(0)?.let { pending.addLast(Visit(it, entry.x0, entry.y0, xm, ym)) }
                node.child(1)?.let { pending.addLast(Visit(it, xm, entry.y0, entry.x1, ym)) }
                node.child(2)?.let { pending.addLast(Visit(it, entry.x0, ym, xm, entry.y1)) }
                node.child(3)?.let { pending.addLast(Visit(it, xm, ym, entry.x1, entry.y1)) }
            }
            order += entry
        }
        for (index in order.indices.reversed()) {
            val entry = order[index]
            val node = entry.node ?: continue
            visitor.visit(node, entry.x0, entry.y0, entry.x1, entry.y1)
        }
        return this
    }

    /** The closest datum to `(x, y)` within [radius]. */
    public fun find(
        px: Double,
        py: Double,
        radius: Double = Double.POSITIVE_INFINITY,
    ): T? {
        var left = x0
        var top = y0
        var right = x1
        var bottom = y1
        var best: T? = null
        var bestSquared = radius * radius
        val cells = ArrayDeque<Visit<T>>()
        rootNode?.let { cells.addLast(Visit(it, left, top, right, bottom)) }

        while (cells.isNotEmpty()) {
            val entry = cells.removeLast()
            val node = entry.node ?: continue
            if (entry.x0 > right || entry.y0 > bottom || entry.x1 < left || entry.y1 < top) continue

            if (!node.isLeaf) {
                val xm = (entry.x0 + entry.x1) / 2.0
                val ym = (entry.y0 + entry.y1) / 2.0
                // Push all four, like d3: the swap below indexes back from the end.
                cells.addLast(Visit(node.child(3), xm, ym, entry.x1, entry.y1))
                cells.addLast(Visit(node.child(2), entry.x0, ym, xm, entry.y1))
                cells.addLast(Visit(node.child(1), xm, entry.y0, entry.x1, ym))
                cells.addLast(Visit(node.child(0), entry.x0, entry.y0, xm, ym))
                val quadrant = (if (py >= ym) 2 else 0) or (if (px >= xm) 1 else 0)
                if (quadrant != 0) {
                    val lastIndex = cells.size - 1
                    val otherIndex = lastIndex - quadrant
                    val swap = cells[lastIndex]
                    cells[lastIndex] = cells[otherIndex]
                    cells[otherIndex] = swap
                }
            } else {
                var current: QuadtreeNode<T>? = node
                while (current != null) {
                    val data = current.data
                    if (data != null) {
                        val dx = px - x(data)
                        val dy = py - y(data)
                        val squared = dx * dx + dy * dy
                        if (squared < bestSquared) {
                            best = data
                            bestSquared = squared
                            val distance = sqrt(bestSquared)
                            left = px - distance
                            top = py - distance
                            right = px + distance
                            bottom = py + distance
                        }
                    }
                    current = current.coincident
                }
            }
        }
        return best
    }

    private fun addPoint(
        px: Double,
        py: Double,
        d: T,
    ) {
        val leaf = QuadtreeNode(d, children = null, next = null)
        var node = rootNode
        if (node == null) {
            rootNode = leaf
            return
        }

        var left = x0
        var top = y0
        var right = x1
        var bottom = y1
        var parent: QuadtreeNode<T>? = null
        var slot = 0

        while (!node!!.isLeaf) {
            val xm = (left + right) / 2.0
            val ym = (top + bottom) / 2.0
            val isRight = px >= xm
            val isBottom = py >= ym
            if (isRight) left = xm else right = xm
            if (isBottom) top = ym else bottom = ym
            parent = node
            slot = (if (isBottom) 2 else 0) or (if (isRight) 1 else 0)
            val child = node.child(slot)
            if (child == null) {
                node.children!![slot] = leaf
                return
            }
            node = child
        }

        val leafNode = node
        val existingData = leafNode.data ?: return
        val existingX = x(existingData)
        val existingY = y(existingData)
        if (px == existingX && py == existingY) {
            leaf.next = leafNode
            if (parent == null) rootNode = leaf else parent.children!![slot] = leaf
            return
        }

        // Split until the existing and the new point fall into different quadrants.
        var currentParent = parent
        var currentSlot = slot
        while (true) {
            val cell = arrayOfNulls<QuadtreeNode<T>>(4)
            val internal = QuadtreeNode<T>(data = null, children = cell, next = null)
            if (currentParent == null) {
                rootNode = internal
            } else {
                currentParent.children!![currentSlot] = internal
            }

            val xm = (left + right) / 2.0
            val ym = (top + bottom) / 2.0
            val isRight = px >= xm
            val isBottom = py >= ym
            if (isRight) left = xm else right = xm
            if (isBottom) top = ym else bottom = ym
            currentSlot = (if (isBottom) 2 else 0) or (if (isRight) 1 else 0)
            val existingSlot = (if (existingY >= ym) 2 else 0) or (if (existingX >= xm) 1 else 0)

            if (currentSlot != existingSlot) {
                cell[existingSlot] = leafNode
                cell[currentSlot] = leaf
                return
            }
            currentParent = internal
        }
    }

    private class Visit<T>(
        val node: QuadtreeNode<T>?,
        val x0: Double,
        val y0: Double,
        val x1: Double,
        val y1: Double,
    )
}

/** Builds an empty quadtree over [T] with the given coordinate accessors. */
public fun <T> quadtree(
    x: (T) -> Double,
    y: (T) -> Double,
): Quadtree<T> = Quadtree(x, y)

/** Builds a quadtree over [points]. */
public fun <T> quadtree(
    points: Iterable<T>,
    x: (T) -> Double,
    y: (T) -> Double,
): Quadtree<T> = Quadtree(x, y).addAll(points)
