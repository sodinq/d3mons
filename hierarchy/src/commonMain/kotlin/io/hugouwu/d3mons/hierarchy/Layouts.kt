package io.hugouwu.d3mons.hierarchy

import kotlin.math.floor

/*
 * Node-link and icicle layouts: d3-hierarchy's stratify, tree, cluster and partition.
 *
 * The tree layout is Buchheim et al.'s linear-time Reingold-Tilford variant, ported with its
 * internal mirror nodes so the contour/thread bookkeeping stays exactly d3's.
 */

/** A hierarchy built from tabular data with id/parentId accessors. */
public fun <T> stratify(
    data: List<T>,
    id: (T) -> Any?,
    parentId: (T) -> Any?,
): Hierarchy<T> {
    val keys = data.map { id(it)?.toString()?.takeIf { value -> value.isNotEmpty() } }
    val parents = data.map { parentId(it)?.toString()?.takeIf { value -> value.isNotEmpty() } }

    val childrenOf = LinkedHashMap<String, MutableList<Int>>()
    val seen = mutableSetOf<String>()
    keys.forEachIndexed { index, key ->
        if (key == null) return@forEachIndexed
        require(seen.add(key)) { "ambiguous id: $key" }
    }

    val roots = mutableListOf<Int>()
    val parentOf = arrayOfNulls<String>(data.size)
    data.indices.forEach { index ->
        val parent = parents[index]
        parentOf[index] = parent
        if (parent == null) {
            roots += index
        } else {
            require(keys.contains(parent)) { "missing parent: $parent" }
            childrenOf.getOrPut(parent) { mutableListOf() } += index
        }
    }
    require(roots.isNotEmpty()) { "no root" }
    require(roots.size == 1) { "multiple roots: ${roots.map { keys[it] }}" }

    val byKey = HashMap<String, Int>()
    keys.forEachIndexed { index, key -> if (key != null) byKey[key] = index }

    var visited = 0
    fun build(
        index: Int,
        parent: Hierarchy<T>?,
    ): Hierarchy<T> {
        visited++
        val node = Hierarchy(data[index], parent, parent?.let { it.depth + 1 } ?: 0)
        for (childIndex in keys[index]?.let { childrenOf[it] } ?: emptyList()) {
            node.children += build(childIndex, node)
        }
        return node
    }

    val root = build(roots.single(), null)
    require(visited == data.size) { "cycle detected among ${data.size - visited} rows" }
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

/** The simplest node-link layout: leaves spread out, parents centred over them. */
public class ClusterLayout<T>
internal constructor(
    public val width: Double,
    public val height: Double,
    public val fixedNodeSize: Boolean,
    public val separation: (Hierarchy<T>, Hierarchy<T>) -> Double,
) {
    public fun size(
        width: Double,
        height: Double,
    ): ClusterLayout<T> = ClusterLayout(width, height, false, separation)

    public fun nodeSize(
        width: Double,
        height: Double,
    ): ClusterLayout<T> = ClusterLayout(width, height, true, separation)

    public fun separation(separation: (Hierarchy<T>, Hierarchy<T>) -> Double): ClusterLayout<T> =
        ClusterLayout(width, height, fixedNodeSize, separation)

    public fun layout(root: Hierarchy<T>): Hierarchy<T> {
        var previous: Hierarchy<T>? = null
        var cursor = 0.0
        root.eachAfter { node ->
            if (node.children.isNotEmpty()) {
                node.x = node.children.sumOf { it.x } / node.children.size
                node.y = 1.0 + node.children.maxOf { it.y }
            } else {
                node.x =
                    if (previous == null) {
                        0.0
                    } else {
                        cursor += separation(node, previous!!)
                        cursor
                    }
                node.y = 0.0
                previous = node
            }
        }

        val left = leafLeft(root)
        val right = leafRight(root)
        val x0 = left.x - separation(left, right) / 2.0
        val x1 = right.x + separation(right, left) / 2.0

        root.eachAfter { node ->
            if (fixedNodeSize) {
                node.x = (node.x - root.x) * width
                node.y = (root.y - node.y) * height
            } else {
                node.x = (node.x - x0) / (x1 - x0) * width
                val ratio = if (root.y != 0.0) node.y / root.y else 1.0
                node.y = (1.0 - ratio) * height
            }
        }
        return root
    }
}

public fun <T> cluster(): ClusterLayout<T> =
    ClusterLayout(1.0, 1.0, false) { a, b -> if (a.parent === b.parent) 1.0 else 2.0 }

/** A tidy node-link layout: Buchheim et al.'s Reingold–Tilford. */
public class TreeLayout<T>
internal constructor(
    public val width: Double,
    public val height: Double,
    public val fixedNodeSize: Boolean,
    public val separation: (Hierarchy<T>, Hierarchy<T>) -> Double,
) {
    public fun size(
        width: Double,
        height: Double,
    ): TreeLayout<T> = TreeLayout(width, height, false, separation)

    public fun nodeSize(
        width: Double,
        height: Double,
    ): TreeLayout<T> = TreeLayout(width, height, true, separation)

    public fun separation(separation: (Hierarchy<T>, Hierarchy<T>) -> Double): TreeLayout<T> =
        TreeLayout(width, height, fixedNodeSize, separation)

    public fun layout(root: Hierarchy<T>): Hierarchy<T> {
        val tree = mirror(root)
        tree.eachAfter { firstWalk(it) }
        tree.parent!!.m = -tree.z
        tree.eachBefore { secondWalk(it) }

        if (fixedNodeSize) {
            root.eachBefore { node ->
                node.x *= width
                node.y = node.depth * height
            }
        } else {
            var left = root
            var right = root
            var bottom = root
            root.eachBefore { node ->
                if (node.x < left.x) left = node
                if (node.x > right.x) right = node
                if (node.depth > bottom.depth) bottom = node
            }
            val s = if (left === right) 1.0 else separation(left, right) / 2.0
            val tx = s - left.x
            val kx = width / (right.x + s + tx)
            val ky = height / (if (bottom.depth != 0) bottom.depth.toDouble() else 1.0)
            root.eachBefore { node ->
                node.x = (node.x + tx) * kx
                node.y = node.depth * ky
            }
        }
        return root
    }

    private fun firstWalk(v: Mirror<T>) {
        val children = v.children
        val siblings = v.parent!!.children!!
        val w = if (v.index > 0) siblings[v.index - 1] else null
        if (children != null) {
            executeShifts(v)
            val midpoint = (children[0]!!.z + children[children.size - 1]!!.z) / 2.0
            if (w != null) {
                v.z = w.z + separation(v.node, w.node)
                v.m = v.z - midpoint
            } else {
                v.z = midpoint
            }
        } else if (w != null) {
            v.z = w.z + separation(v.node, w.node)
        }
        v.parent!!.ancestorDefault = apportion(v, w, v.parent!!.ancestorDefault ?: siblings[0])
    }

    private fun secondWalk(v: Mirror<T>) {
        v.node.x = v.z + v.parent!!.m
        v.m += v.parent!!.m
    }

    private fun apportion(
        v: Mirror<T>,
        w: Mirror<T>?,
        defaultAncestor: Mirror<T>?,
    ): Mirror<T>? {
        var ancestor = defaultAncestor
        if (w != null) {
            var vip: Mirror<T>? = v
            var vop: Mirror<T>? = v
            var vim: Mirror<T>? = w
            var vom: Mirror<T>? = v.parent!!.children!![0]
            var sip = v.m
            var sop = v.m
            var sim = w.m
            var som = vom!!.m

            while (true) {
                vim = vim?.let { nextRight(it) }
                vip = vip?.let { nextLeft(it) }
                if (vim == null || vip == null) break
                vom = vom?.let { nextLeft(it) }
                vop = vop?.let { nextRight(it) }
                vop!!.ancestor = v
                val shift = vim.z + sim - vip.z - sip + separation(vim.node, vip.node)
                if (shift > 0) {
                    moveSubtree(nextAncestor(vim, v, ancestor), v, shift)
                    sip += shift
                    sop += shift
                }
                sim += vim.m
                sip += vip.m
                som += vom!!.m
                sop += vop.m
            }
            vop?.let { outermost ->
                if (vim != null && nextRight(outermost) == null) {
                    outermost.thread = vim
                    outermost.m += sim - sop
                }
            }
            if (vip != null && nextLeft(vom) == null) {
                vom.thread = vip
                vom.m += sip - som
                ancestor = v
            }
        }
        return ancestor
    }

    private fun moveSubtree(
        wm: Mirror<T>,
        wp: Mirror<T>,
        shift: Double,
    ) {
        val change = shift / (wp.index - wm.index)
        wp.c -= change
        wp.s += shift
        wm.c += change
        wp.z += shift
        wp.m += shift
    }

    private fun executeShifts(v: Mirror<T>) {
        var shift = 0.0
        var change = 0.0
        val children = v.children!!
        for (index in children.indices.reversed()) {
            val w = children[index]!!
            w.z += shift
            w.m += shift
            change += w.c
            shift += w.s + change
        }
    }

    private fun nextLeft(v: Mirror<T>): Mirror<T>? = v.children?.firstOrNull() ?: v.thread

    private fun nextRight(v: Mirror<T>): Mirror<T>? = v.children?.lastOrNull() ?: v.thread

    private fun nextAncestor(
        vim: Mirror<T>,
        v: Mirror<T>,
        ancestor: Mirror<T>?,
    ): Mirror<T> = if (vim.ancestor.parent === v.parent) vim.ancestor else ancestor ?: v

    private class Mirror<T>(
        val node: Hierarchy<T>,
        val index: Int,
    ) {
        var parent: Mirror<T>? = null
        var children: Array<Mirror<T>?>? = null
        var ancestorDefault: Mirror<T>? = null
        var ancestor: Mirror<T> = this
        var z: Double = 0.0
        var m: Double = 0.0
        var c: Double = 0.0
        var s: Double = 0.0
        var thread: Mirror<T>? = null

        fun eachBefore(block: (Mirror<T>) -> Unit) {
            val stack = ArrayDeque<Mirror<T>>()
            stack.addLast(this)
            while (stack.isNotEmpty()) {
                val current = stack.removeLast()
                block(current)
                current.children?.let { children ->
                    for (index in children.indices.reversed()) children[index]?.let {
                        stack.addLast(it)
                    }
                }
            }
        }

        fun eachAfter(block: (Mirror<T>) -> Unit) {
            val pending = ArrayDeque<Mirror<T>>()
            val order = mutableListOf<Mirror<T>>()
            pending.addLast(this)
            while (pending.isNotEmpty()) {
                val current = pending.removeLast()
                order += current
                current.children?.forEach { child -> child?.let { pending.addLast(it) } }
            }
            for (index in order.indices.reversed()) block(order[index])
        }
    }

    private fun mirror(root: Hierarchy<T>): Mirror<T> {
        val tree = Mirror(root, 0)
        val pending = ArrayDeque<Mirror<T>>()
        pending.addLast(tree)
        while (pending.isNotEmpty()) {
            val node = pending.removeLast()
            if (node.node.children.isNotEmpty()) {
                node.children = arrayOfNulls(node.node.children.size)
                for (index in node.node.children.indices.reversed()) {
                    val child = Mirror(node.node.children[index], index)
                    child.parent = node
                    node.children!![index] = child
                    pending.addLast(child)
                }
            }
        }
        val preRoot = Mirror(root, 0)
        preRoot.children = arrayOf(tree)
        tree.parent = preRoot
        return tree
    }
}

public fun <T> tree(): TreeLayout<T> =
    TreeLayout(1.0, 1.0, false) { a, b -> if (a.parent === b.parent) 1.0 else 2.0 }

/** An icicle layout: each depth gets a horizontal band, width proportional to value. */
public class PartitionLayout<T>
internal constructor(
    public val width: Double,
    public val height: Double,
    public val padding: Double,
    public val round: Boolean,
) {
    public fun size(
        width: Double,
        height: Double,
    ): PartitionLayout<T> = PartitionLayout(width, height, padding, round)

    public fun padding(padding: Double): PartitionLayout<T> =
        PartitionLayout(width, height, padding, round)

    public fun round(round: Boolean): PartitionLayout<T> =
        PartitionLayout(width, height, padding, round)

    public fun layout(root: Hierarchy<T>): Hierarchy<T> {
        val depthCount = root.height + 1
        root.x0 = padding
        root.y0 = padding
        root.x1 = width
        root.y1 = height / depthCount

        root.eachBefore { node ->
            if (node.children.isNotEmpty()) {
                diceChildren(
                    node,
                    node.x0,
                    height * (node.depth + 1) / depthCount,
                    node.x1,
                    height * (node.depth + 2) / depthCount,
                )
            }
            var left = node.x0
            var top = node.y0
            var right = node.x1 - padding
            var bottom = node.y1 - padding
            if (right < left) {
                val middle = (left + right) / 2.0
                left = middle
                right = middle
            }
            if (bottom < top) {
                val middle = (top + bottom) / 2.0
                top = middle
                bottom = middle
            }
            node.x0 = left
            node.y0 = top
            node.x1 = right
            node.y1 = bottom
        }

        if (round) {
            root.eachBefore { node ->
                node.x0 = roundHalfUp(node.x0)
                node.y0 = roundHalfUp(node.y0)
                node.x1 = roundHalfUp(node.x1)
                node.y1 = roundHalfUp(node.y1)
            }
        }
        return root
    }

    private fun diceChildren(
        parent: Hierarchy<T>,
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
    ) {
        val scale = if (parent.value != 0.0) (x1 - x0) / parent.value else 0.0
        var cursor = x0
        for (node in parent.children) {
            node.y0 = y0
            node.y1 = y1
            node.x0 = cursor
            cursor += node.value * scale
            node.x1 = cursor
        }
    }

    private fun roundHalfUp(value: Double): Double = floor(value + 0.5)
}

public fun <T> partition(): PartitionLayout<T> = PartitionLayout(1.0, 1.0, 0.0, false)

private fun <T> leafLeft(node: Hierarchy<T>): Hierarchy<T> {
    var current = node
    while (current.children.isNotEmpty()) current = current.children[0]
    return current
}

private fun <T> leafRight(node: Hierarchy<T>): Hierarchy<T> {
    var current = node
    while (current.children.isNotEmpty()) current = current.children[current.children.size - 1]
    return current
}
