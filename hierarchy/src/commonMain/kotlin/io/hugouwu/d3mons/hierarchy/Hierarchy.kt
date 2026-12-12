package io.hugouwu.d3mons.hierarchy

/**
 * One node of a hierarchy: data plus parent/children links, a value from [sum], and a rectangle
 * written by a layout.
 *
 * Layouts mutate the value and rectangle fields in place, like d3; that is the one exception to the
 * library's value style, because a layout over thousands of nodes should not allocate a parallel
 * tree. Read `x0/y0/x1/y1` after [Treemap.layout] returns.
 */
public class Hierarchy<T>
internal constructor(
    public val data: T,
    public val parent: Hierarchy<T>?,
    public val depth: Int,
) {
    public val children: MutableList<Hierarchy<T>> = mutableListOf()

    /** Aggregated value written by [sum]; leaves contribute their accessor value. */
    public var value: Double = 0.0

    public var height: Int = 0

    /** Node centre, written by tree/cluster/pack layouts. */
    public var x: Double = 0.0
    public var y: Double = 0.0

    /** Node radius, written by [PackLayout]. */
    public var r: Double = 0.0

    public var x0: Double = 0.0
    public var y0: Double = 0.0
    public var x1: Double = 0.0
    public var y1: Double = 0.0

    /**
     * Squarify rows from the last layout; reused by [Tiles.resquarify] to keep orientation stable.
     */
    internal var squarifyRows: List<SquarifyRow>? = null
    internal var squarifyRatio: Double = 0.0

    public val isLeaf: Boolean
        get() = children.isEmpty()

    public val width: Double
        get() = x1 - x0

    public val area: Double
        get() = width * (y1 - y0)

    /** Post-order aggregation: each node's value is its own accessor value plus its children's. */
    public fun sum(valueOf: (T) -> Double): Hierarchy<T> {
        eachAfter { node ->
            node.value = valueOf(node.data)
            for (child in node.children) node.value += child.value
        }
        return this
    }

    public fun sort(comparator: Comparator<Hierarchy<T>>): Hierarchy<T> {
        eachBefore { node -> node.children.sortWith(comparator) }
        return this
    }

    public fun each(block: (Hierarchy<T>) -> Unit): Hierarchy<T> {
        for (node in descendants()) block(node)
        return this
    }

    public fun eachBefore(block: (Hierarchy<T>) -> Unit): Hierarchy<T> {
        val stack = ArrayDeque<Hierarchy<T>>()
        stack.addLast(this)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            block(node)
            for (index in node.children.indices.reversed()) stack.addLast(node.children[index])
        }
        return this
    }

    public fun eachAfter(block: (Hierarchy<T>) -> Unit): Hierarchy<T> {
        val stack = ArrayDeque<Pair<Hierarchy<T>, Boolean>>()
        stack.addLast(this to false)
        while (stack.isNotEmpty()) {
            val (node, visited) = stack.removeLast()
            if (visited) {
                block(node)
            } else {
                stack.addLast(node to true)
                // Push in reverse so siblings pop in their declared order, like d3.
                for (child in node.children.reversed()) stack.addLast(child to false)
            }
        }
        return this
    }

    public fun leaves(): List<Hierarchy<T>> {
        val result = mutableListOf<Hierarchy<T>>()
        eachBefore { node -> if (node.isLeaf) result += node }
        return result
    }

    public fun descendants(): List<Hierarchy<T>> {
        val result = mutableListOf<Hierarchy<T>>()
        eachBefore { result += it }
        return result
    }

    override fun toString(): String = "Hierarchy(${data}, depth=$depth, value=$value)"
}

/** Builds a hierarchy over [rootData], recursing through [children]. */
public fun <T> hierarchy(
    rootData: T,
    children: (T) -> List<T>?,
): Hierarchy<T> {
    val root = Hierarchy(rootData, parent = null, depth = 0)
    val pending = ArrayDeque<Hierarchy<T>>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        val node = pending.removeLast()
        val childData = children(node.data) ?: continue
        for (data in childData) {
            val child = Hierarchy(data, parent = node, depth = node.depth + 1)
            node.children += child
            pending.addLast(child)
        }
    }
    // d3's computeHeight: walk up until an ancestor already knows its height.
    root.eachBefore { node ->
        var height = 0
        var current: Hierarchy<T>? = node
        while (true) {
            current!!.height = height
            current = current.parent ?: break
            height++
            if (current.height >= height) break
        }
    }
    return root
}

/** Depth-first search for the node whose data equals [predicate]. */
public fun <T> Hierarchy<T>.find(predicate: (T) -> Boolean): Hierarchy<T>? =
    descendants().firstOrNull { predicate(it.data) }
