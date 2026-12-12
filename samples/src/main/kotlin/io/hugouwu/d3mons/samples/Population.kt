package io.hugouwu.d3mons.samples

import io.hugouwu.d3mons.color.Color
import io.hugouwu.d3mons.dsv.Dsv
import io.hugouwu.d3mons.format.Formats
import io.hugouwu.d3mons.geometry.Affine
import io.hugouwu.d3mons.geometry.PathBuilder
import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.geometry.Rect
import io.hugouwu.d3mons.hierarchy.Hierarchy
import io.hugouwu.d3mons.hierarchy.Tiles
import io.hugouwu.d3mons.hierarchy.hierarchy
import io.hugouwu.d3mons.hierarchy.treemap
import io.hugouwu.d3mons.interpolate.ColorSpace
import io.hugouwu.d3mons.interpolate.Interpolators
import io.hugouwu.d3mons.render.NodeId
import io.hugouwu.d3mons.render.Paint
import io.hugouwu.d3mons.render.Scene
import io.hugouwu.d3mons.render.Stroke
import io.hugouwu.d3mons.render.Style
import io.hugouwu.d3mons.render.TextMeasurer
import io.hugouwu.d3mons.render.TextStyle
import io.hugouwu.d3mons.render.scene
import kotlin.math.sqrt

/**
 * The Observable "population treemap" example on the US census data: region → division → state,
 * treemapped per decade, with the future-year outline boxes behind it.
 *
 * The layout mutates its hierarchy, so one [CensusData] owns one tree; call [frames] once and
 * interpolate between the results per animation frame.
 */
public data class CensusState(
    val name: String,
    val region: String,
    val division: String,
    val values: DoubleArray,
)

public sealed interface CensusNode {
    val name: String

    public data class Root(
        override val name: String = "",
    ) : CensusNode {
        val regions: MutableList<Region> = mutableListOf()
    }

    public data class Region(
        override val name: String,
    ) : CensusNode {
        val divisions: MutableList<Division> = mutableListOf()
    }

    public data class Division(
        override val name: String,
        val region: String,
    ) : CensusNode {
        val states: MutableList<Leaf> = mutableListOf()
    }

    public data class Leaf(val state: CensusState) : CensusNode {
        override val name: String
            get() = state.name
    }
}

/** One treemap cell: a state, already translated into scene coordinates. */
public data class LeafShape(
    val name: String,
    val region: String,
    val value: Double,
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
) {
    fun plus(
        other: LeafShape,
        t: Double,
    ): LeafShape =
        LeafShape(
            name = name,
            region = region,
            value = value + (other.value - value) * t,
            x0 = lerp(x0, other.x0, t),
            y0 = lerp(y0, other.y0, t),
            x1 = lerp(x1, other.x1, t),
            y1 = lerp(y1, other.y1, t),
        )
}

/** The outline box for one decade's total, sized by sqrt of its share of the maximum. */
public data class BoxShape(
    val year: Int,
    val total: Double,
    val k: Double,
    val opacity: Double,
) {
    fun plus(
        other: BoxShape,
        t: Double,
    ): BoxShape =
        BoxShape(
            year = year,
            total = total + (other.total - total) * t,
            k = lerp(k, other.k, t),
            opacity = lerp(opacity, other.opacity, t),
        )
}

public data class TreemapFrame(
    val index: Double,
    val leaves: List<LeafShape>,
    val boxes: List<BoxShape>,
)

private fun lerp(
    start: Double,
    end: Double,
    t: Double,
): Double = start + (end - start) * t

/** Interpolates two frames the way the original transition does: rects, values and box opacity. */
public fun tween(
    from: TreemapFrame,
    to: TreemapFrame,
    t: Double,
): TreemapFrame {
    val byName = to.leaves.associateBy { it.name }
    val leaves = from.leaves.mapNotNull { leaf -> byName[leaf.name]?.let { leaf.plus(it, t) } }
    val boxes = from.boxes.zip(to.boxes).map { (start, end) -> start.plus(end, t) }
    return TreemapFrame(lerp(from.index, to.index, t), leaves, boxes)
}

public class CensusData
internal constructor(
    public val years: List<Int>,
    public val width: Double,
    public val height: Double,
    private val data: CensusNode.Root,
    private val maxTotal: Double,
    /** Region names in first-seen order, used for the faded categorical palette. */
    public val regions: List<String>,
) {
    private val hierarchy: Hierarchy<CensusNode> =
        hierarchy<CensusNode>(data) { node ->
                when (node) {
                    is CensusNode.Root -> node.regions.toList()
                    is CensusNode.Region -> node.divisions.toList()
                    is CensusNode.Division -> node.states.toList()
                    is CensusNode.Leaf -> null
                }
            }
            .sum { node -> if (node is CensusNode.Leaf) node.state.values.sumOf { it } else 0.0 }
            .sort(compareByDescending { it.value })

    private val treemap =
        treemap<CensusNode>()
            .tile(Tiles.resquarify)
            .padding { if (it.height == 1) 1.0 else 0.0 }
            .round(true)

    init {
        // Prime the resquarify rows from the all-years totals, exactly like the original chart.
        // Laying out a single decade first would lock the animation to that decade''s shape.
        treemap.size(width, height).layout(hierarchy)
    }

    /** Stable ids for the leaves, so hit testing can map back to a state. */
    public val nodeIds: Map<String, NodeId> =
        hierarchy
            .leaves()
            .mapIndexed { index, leaf -> leaf.data.name to NodeId(index.toLong()) }
            .toMap()

    private val namesById: Map<NodeId, String> =
        nodeIds.entries.associate { (name, id) -> id to name }

    public fun nameOf(id: NodeId?): String? = id?.let { namesById[it] }

    public fun totalAt(index: Int): Double =
        hierarchy.leaves().sumOf { (it.data as CensusNode.Leaf).state.values[index] }

    /** Lays the tree out for one decade; resquarify keeps the row structure between calls. */
    public fun frameAt(index: Int): TreemapFrame {
        hierarchy.sum { node -> if (node is CensusNode.Leaf) node.state.values[index] else 0.0 }
        val total = totalAt(index)
        val k = if (maxTotal > 0.0) sqrt(total / maxTotal) else 0.0
        treemap.size(width * k, height * k).layout(hierarchy)
        val tx = (1.0 - k) / 2.0 * width
        val ty = (1.0 - k) / 2.0 * height

        val leaves =
            hierarchy.leaves().map { leaf ->
                val state = (leaf.data as CensusNode.Leaf).state
                LeafShape(
                    name = state.name,
                    region = state.region,
                    value = state.values[index],
                    x0 = leaf.x0 + tx,
                    y0 = leaf.y0 + ty,
                    x1 = leaf.x1 + tx,
                    y1 = leaf.y1 + ty,
                )
            }
        val boxes =
            years.indices.map { yearIndex ->
                val yearTotal = totalAt(yearIndex)
                BoxShape(
                    year = years[yearIndex],
                    total = yearTotal,
                    k = if (maxTotal > 0.0) sqrt(yearTotal / maxTotal) else 0.0,
                    opacity = if (yearIndex >= index) 1.0 else 0.0,
                )
            }
        return TreemapFrame(index.toDouble(), leaves, boxes)
    }

    /** All decades in order; the layout runs once per frame, which the animation then reuses. */
    public fun frames(): List<TreemapFrame> = years.indices.map { frameAt(it) }

    /** Frame for a continuous index, interpolated between the two surrounding decades. */
    public fun frameAt(position: Double): TreemapFrame {
        val clamped = position.coerceIn(0.0, years.lastIndex.toDouble())
        val from = clamped.toInt()
        val to = (from + 1).coerceAtMost(years.lastIndex)
        return if (from == to) frameAt(from) else tween(frameAt(from), frameAt(to), clamped - from)
    }
}

public fun loadCensus(
    width: Double = 928.0,
    height: Double = 928.0,
): CensusData {
    val tsv = Dsv.readTsv(resource("/census/population.tsv"))
    val regions = Dsv.readCsv(resource("/census/census-regions.csv")).records()

    val yearColumns = tsv.header.drop(1).takeWhile { it.toIntOrNull() != null }
    val years = yearColumns.map { it.toInt() }.sorted()
    val columnOf = yearColumns.withIndex().associate { it.value.toInt() to it.index }

    val regionOf = regions.associate { it["State"] to it["Region"] }
    val divisionOf = regions.associate { it["State"] to it["Division"] }

    val root = CensusNode.Root()
    val states = mutableListOf<CensusState>()

    for (row in tsv.rows) {
        val name = row.getOrNull(0)?.trim().orEmpty()
        if (name.isEmpty() || name == "UNITED STATES") continue
        val region = regionOf[name] ?: continue
        val division = divisionOf[name] ?: continue
        val values =
            DoubleArray(years.size) { yearIndex ->
                val cell =
                    row.getOrNull(columnOf.getValue(years[yearIndex]) + 1)?.replace(",", "")?.trim()
                cell?.toDoubleOrNull() ?: 0.0
            }
        states += CensusState(name, region, division, values)
    }

    val regionIndex = mutableMapOf<String, CensusNode.Region>()
    val divisionIndex = mutableMapOf<Pair<String, String>, CensusNode.Division>()
    for (state in states) {
        val region =
            regionIndex.getOrPut(state.region) {
                CensusNode.Region(state.region).also { root.regions += it }
            }
        val division =
            divisionIndex.getOrPut(state.region to state.division) {
                CensusNode.Division(state.division, state.region).also { region.divisions += it }
            }
        division.states += CensusNode.Leaf(state)
    }

    val maxTotal = years.indices.maxOf { index -> states.sumOf { it.values[index] } }
    return CensusData(years, width, height, root, maxTotal, root.regions.map { it.name })
}

private fun resource(path: String): String {
    val stream = object {}.javaClass.getResourceAsStream(path) ?: error("missing resource $path")
    return stream.bufferedReader(Charsets.UTF_8).readText()
}

private val category10 =
    listOf(
            "#1f77b4",
            "#ff7f0e",
            "#2ca02c",
            "#d62728",
            "#9467bd",
            "#8c564b",
            "#e377c2",
            "#7f7f7f",
            "#bcbd22",
            "#17becf",
        )
        .map { Color.parse(it)!! }

private val labelGrey = Color.parse("#777777")!!
private val boxStroke = Color.parse("#cccccc")!!
private val hoverInk = Color.parse("#111827")!!
private const val FONT_SIZE = 10.0

/**
 * Renders [frame] as a scene. [hovered] outlines one leaf, which is how the Compose app highlights
 * the pointer target without a separate overlay layer.
 */
public fun populationScene(
    data: CensusData,
    frame: TreemapFrame,
    measurer: TextMeasurer,
    hovered: NodeId? = null,
    topOffset: Double = 20.0,
): Scene {
    val colors: Map<String, Color> =
        data.regions
            .mapIndexed { index, region -> region to faded(category10[index % category10.size]) }
            .toMap()

    return scene(
        data.width,
        data.height + topOffset,
        measurer = measurer,
    ) {
        // Later decades first, so the smallest (earliest visible) box ends up in front.
        for (box in frame.boxes.asReversed()) {
            if (box.opacity < 0.01) continue
            val left = (1.0 - box.k) / 2.0 * data.width
            val top = (1.0 - box.k) / 2.0 * data.height
            group(groupTransform = Affine.translate(left, top + topOffset), opacity = box.opacity) {
                rect(
                    Rect.of(0.0, 0.0, box.k * data.width, box.k * data.height),
                    Style.stroked(boxStroke),
                )
                val yearText = box.year.toString()
                val yearStyle = TextStyle(size = FONT_SIZE, weight = 600)
                text(yearText, Point(0.0, -6.0), yearStyle, color = labelGrey)
                text(
                    Formats.number(",d")(box.total),
                    Point(measurer.measure("$yearText ", yearStyle).advance, -6.0),
                    TextStyle(size = FONT_SIZE),
                    color = labelGrey,
                )
            }
        }

        for (leaf in frame.leaves) {
            val width = leaf.x1 - leaf.x0
            val height = leaf.y1 - leaf.y0
            if (width <= 0.0 || height <= 0.0) continue
            val color = colors[leaf.region] ?: category10[0]
            val id = data.nodeIds[leaf.name]
            val style =
                if (id != null && id == hovered) {
                    Style(
                        fill = Paint.Solid(color),
                        stroke = Stroke(paint = Paint.Solid(hoverInk), width = 1.5),
                    )
                } else {
                    Style.filled(color)
                }
            group(groupTransform = Affine.translate(leaf.x0, leaf.y0 + topOffset)) {
                rect(Rect.of(0.0, 0.0, width, height), style, id = id)
                group(
                    clip = PathBuilder().apply { rect(Rect.of(0.0, 0.0, width, height)) }.build(),
                ) {
                    text(leaf.name, Point(3.0, 1.1 * FONT_SIZE), TextStyle(size = FONT_SIZE))
                    text(
                        Formats.number(",d")(leaf.value),
                        Point(3.0, 2.3 * FONT_SIZE),
                        TextStyle(size = FONT_SIZE),
                        opacity = 0.7,
                    )
                }
            }
        }
    }
}

private fun faded(color: Color): Color =
    Interpolators.color(color, Color.White, ColorSpace.Rgb)(0.5)
