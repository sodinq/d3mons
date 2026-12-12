package io.hugouwu.d3mons.hierarchy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Circle packing: d3-hierarchy's pack, including its own fixed-seed LCG. That detail matters —
 * packing is inherently order-dependent, so d3 ships a deterministic shuffle, and reproducing it
 * keeps layouts identical run to run and comparable to d3.
 */

private const val LCG_A: Long = 1664525
private const val LCG_C: Long = 1013904223
private const val LCG_M: Long = 4294967296

private class Lcg {
    private var state: Long = 1

    fun next(): Double {
        state = (LCG_A * state + LCG_C) % LCG_M
        return state.toDouble() / LCG_M
    }
}

private class Circle(
    var x: Double,
    var y: Double,
    var r: Double,
)

private class ChainNode(
    val circle: Circle,
) {
    var next: ChainNode? = null
    var previous: ChainNode? = null
}

/** Circle-packing layout: leaves sized by value, parents enclosing their children. */
public class PackLayout<T>
internal constructor(
    public val width: Double,
    public val height: Double,
    public val padding: (Hierarchy<T>) -> Double,
    public val fixedRadius: ((Hierarchy<T>) -> Double)?,
) {
    public fun size(
        width: Double,
        height: Double,
    ): PackLayout<T> = PackLayout(width, height, padding, fixedRadius)

    public fun padding(padding: (Hierarchy<T>) -> Double): PackLayout<T> =
        PackLayout(width, height, padding, fixedRadius)

    public fun radius(radius: ((Hierarchy<T>) -> Double)?): PackLayout<T> =
        PackLayout(width, height, padding, radius)

    public fun layout(root: Hierarchy<T>): Hierarchy<T> {
        val random = Lcg()
        root.x = width / 2.0
        root.y = height / 2.0

        val fixed = fixedRadius
        if (fixed != null) {
            root.eachBefore { node -> if (node.isLeaf) node.r = max(0.0, fixed(node)) }
            root.eachAfter { node -> packChildren(node, padding, 0.5, random) }
            root.eachBefore { node -> translateChild(node, 1.0) }
        } else {
            root.eachBefore { node -> if (node.isLeaf) node.r = max(0.0, sqrt(node.value)) }
            root.eachAfter { node -> packChildren(node, { 0.0 }, 1.0, random) }
            val scale = root.r / min(width, height)
            root.eachAfter { node -> packChildren(node, padding, scale, random) }
            val fit = min(width, height) / (2.0 * root.r)
            root.eachBefore { node -> translateChild(node, fit) }
        }
        return root
    }

    private fun packChildren(
        node: Hierarchy<T>,
        paddingFor: (Hierarchy<T>) -> Double,
        scale: Double,
        random: Lcg,
    ) {
        if (node.children.isEmpty()) return
        val pad = paddingFor(node) * scale
        val circles = ArrayList<Circle>(node.children.size)
        if (pad.isFinite() && pad != 0.0) {
            for (child in node.children) child.r += pad
        }
        for (child in node.children) circles += Circle(child.x, child.y, child.r)
        val radius = packSiblings(circles, random)
        circles.forEachIndexed { index, circle ->
            node.children[index].x = circle.x
            node.children[index].y = circle.y
        }
        if (pad.isFinite() && pad != 0.0) {
            for (child in node.children) child.r -= pad
        }
        node.r = radius + (if (pad.isFinite()) pad else 0.0)
    }

    private fun translateChild(
        node: Hierarchy<T>,
        scale: Double,
    ) {
        node.r *= scale
        val parent = node.parent ?: return
        node.x = parent.x + scale * node.x
        node.y = parent.y + scale * node.y
    }
}

public fun <T> pack(): PackLayout<T> = PackLayout(1.0, 1.0, { 0.0 }, null)

private fun shuffle(
    circles: MutableList<Circle>,
    random: Lcg,
) {
    var remaining = circles.size
    while (remaining > 0) {
        val index = (random.next() * remaining--).toInt()
        val swap = circles[remaining]
        circles[remaining] = circles[index]
        circles[index] = swap
    }
}

private fun packSiblings(
    input: List<Circle>,
    random: Lcg,
): Double {
    val n = input.size
    if (n == 0) return 0.0
    val circles = input.toMutableList()

    val first = circles[0]
    first.x = 0.0
    first.y = 0.0
    if (n == 1) return first.r

    val second = circles[1]
    first.x = -second.r
    second.x = first.r
    second.y = 0.0
    if (n == 2) return first.r + second.r

    val a = first
    val b = second
    place(b, a, circles[2])
    var c = circles[2]

    var aNode = ChainNode(a)
    var bNode = ChainNode(b)
    val cNode = ChainNode(c)
    aNode.next = cNode
    cNode.previous = bNode
    bNode.next = aNode
    aNode.previous = cNode
    cNode.next = bNode
    bNode.previous = aNode

    var index = 3
    while (index < circles.size) {
        c = circles[index]
        place(aNode.circle, bNode.circle, c)
        val newNode = ChainNode(c)

        var j = bNode.next!!
        var k = aNode.previous!!
        var sj = bNode.circle.r
        var sk = aNode.circle.r
        var retry = false

        do {
            if (sj <= sk) {
                if (intersects(j.circle, newNode.circle)) {
                    bNode = j
                    aNode.next = bNode
                    bNode.previous = aNode
                    retry = true
                    break
                }
                sj += j.circle.r
                j = j.next!!
            } else {
                if (intersects(k.circle, newNode.circle)) {
                    aNode = k
                    aNode.next = bNode
                    bNode.previous = aNode
                    retry = true
                    break
                }
                sk += k.circle.r
                k = k.previous!!
            }
        } while (j !== k.next)

        if (retry) continue

        newNode.previous = aNode
        newNode.next = bNode
        aNode.next = newNode
        bNode.previous = newNode
        bNode = newNode

        var scoreBest = score(aNode)
        var walk = aNode
        var next = walk.next
        while (next !== bNode) {
            walk = next!!
            val candidate = score(walk)
            if (candidate < scoreBest) {
                aNode = walk
                scoreBest = candidate
            }
            next = walk.next
        }
        bNode = aNode.next!!
        index++
    }

    val chain = mutableListOf<Circle>()
    chain += bNode.circle
    var walk = bNode.next
    while (walk !== bNode) {
        chain += walk!!.circle
        walk = walk.next
    }
    val enclosing = enclose(chain, random)

    for (circle in circles) {
        circle.x -= enclosing.x
        circle.y -= enclosing.y
    }
    return enclosing.r
}

private fun score(node: ChainNode): Double {
    val a = node.circle
    val b = node.next!!.circle
    val ab = a.r + b.r
    val dx = (a.x * b.r + b.x * a.r) / ab
    val dy = (a.y * b.r + b.y * a.r) / ab
    return dx * dx + dy * dy
}

private fun place(
    b: Circle,
    a: Circle,
    c: Circle,
) {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val d2 = dx * dx + dy * dy
    if (d2 != 0.0) {
        var a2 = a.r + c.r
        a2 *= a2
        var b2 = b.r + c.r
        b2 *= b2
        if (a2 > b2) {
            val x = (d2 + b2 - a2) / (2.0 * d2)
            val y = sqrt(max(0.0, b2 / d2 - x * x))
            c.x = b.x - x * dx - y * dy
            c.y = b.y - x * dy + y * dx
        } else {
            val x = (d2 + a2 - b2) / (2.0 * d2)
            val y = sqrt(max(0.0, a2 / d2 - x * x))
            c.x = a.x + x * dx - y * dy
            c.y = a.y + x * dy + y * dx
        }
    } else {
        c.x = a.x + c.r
        c.y = a.y
    }
}

private fun intersects(
    a: Circle,
    b: Circle,
): Boolean {
    val dr = a.r + b.r - 1e-6
    val dx = b.x - a.x
    val dy = b.y - a.y
    return dr > 0.0 && dr * dr > dx * dx + dy * dy
}

private fun enclose(
    circles: List<Circle>,
    random: Lcg,
): Circle = packEncloseRandom(circles, random)

private fun packEncloseRandom(
    circles: List<Circle>,
    random: Lcg,
): Circle {
    val shuffled = circles.toMutableList()
    shuffle(shuffled, random)
    val n = shuffled.size
    var i = 0
    var basis = mutableListOf<Circle>()
    var enclosing: Circle? = null
    while (i < n) {
        val p = shuffled[i]
        val current = enclosing
        if (current != null && enclosesWeak(current, p)) {
            i++
        } else {
            basis = extendBasis(basis, p).toMutableList()
            enclosing = encloseBasis(basis)
            i = 0
        }
    }
    return enclosing ?: Circle(0.0, 0.0, 0.0)
}

private fun extendBasis(
    basis: List<Circle>,
    p: Circle,
): List<Circle> {
    if (enclosesWeakAll(p, basis)) return listOf(p)

    for (b in basis) {
        if (enclosesNot(p, b) && enclosesWeakAll(encloseBasis2(b, p), basis)) {
            return listOf(b, p)
        }
    }

    for (i in 0 until basis.size - 1) {
        for (j in i + 1 until basis.size) {
            val bi = basis[i]
            val bj = basis[j]
            if (
                enclosesNot(encloseBasis2(bi, bj), p) &&
                    enclosesNot(encloseBasis2(bi, p), bj) &&
                    enclosesNot(encloseBasis2(bj, p), bi) &&
                    enclosesWeakAll(encloseBasis3(bi, bj, p), basis)
            ) {
                return listOf(bi, bj, p)
            }
        }
    }
    error("could not extend the enclosing basis")
}

private fun enclosesNot(
    a: Circle,
    b: Circle,
): Boolean {
    val dr = a.r - b.r
    val dx = b.x - a.x
    val dy = b.y - a.y
    return dr < 0.0 || dr * dr < dx * dx + dy * dy
}

private fun enclosesWeak(
    a: Circle,
    b: Circle,
): Boolean {
    val dr = a.r - b.r + max(a.r, max(b.r, 1.0)) * 1e-9
    val dx = b.x - a.x
    val dy = b.y - a.y
    return dr > 0.0 && dr * dr > dx * dx + dy * dy
}

private fun enclosesWeakAll(
    a: Circle,
    basis: List<Circle>,
): Boolean = basis.all { enclosesWeak(a, it) }

private fun encloseBasis(basis: List<Circle>): Circle =
    when (basis.size) {
        1 -> encloseBasis1(basis[0])
        2 -> encloseBasis2(basis[0], basis[1])
        else -> encloseBasis3(basis[0], basis[1], basis[2])
    }

private fun encloseBasis1(a: Circle): Circle = Circle(a.x, a.y, a.r)

private fun encloseBasis2(
    a: Circle,
    b: Circle,
): Circle {
    val x21 = b.x - a.x
    val y21 = b.y - a.y
    val r21 = b.r - a.r
    val l = sqrt(x21 * x21 + y21 * y21)
    return Circle(
        x = (a.x + b.x + x21 / l * r21) / 2.0,
        y = (a.y + b.y + y21 / l * r21) / 2.0,
        r = (l + a.r + b.r) / 2.0,
    )
}

private fun encloseBasis3(
    a: Circle,
    b: Circle,
    c: Circle,
): Circle {
    val a2 = a.x - b.x
    val a3 = a.x - c.x
    val b2 = a.y - b.y
    val b3 = a.y - c.y
    val c2 = b.r - a.r
    val c3 = c.r - a.r
    val d1 = a.x * a.x + a.y * a.y - a.r * a.r
    val d2 = d1 - b.x * b.x - b.y * b.y + b.r * b.r
    val d3 = d1 - c.x * c.x - c.y * c.y + c.r * c.r
    val ab = a3 * b2 - a2 * b3
    val xa = (b2 * d3 - b3 * d2) / (ab * 2.0) - a.x
    val xb = (b3 * c2 - b2 * c3) / ab
    val ya = (a3 * d2 - a2 * d3) / (ab * 2.0) - a.y
    val yb = (a2 * c3 - a3 * c2) / ab
    val bigA = xb * xb + yb * yb - 1.0
    val bigB = 2.0 * (a.r + xa * xb + ya * yb)
    val bigC = xa * xa + ya * ya - a.r * a.r
    val r =
        -(if (abs(bigA) > 1e-6) (bigB + sqrt(bigB * bigB - 4.0 * bigA * bigC)) / (2.0 * bigA)
        else bigC / bigB)
    return Circle(a.x + xa + xb * r, a.y + ya + yb * r, r)
}
