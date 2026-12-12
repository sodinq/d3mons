package io.hugouwu.d3mons.examples.compose

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.hugouwu.d3mons.color.Color
import io.hugouwu.d3mons.compose.Chart
import io.hugouwu.d3mons.compose.ComposeTextMeasurer
import io.hugouwu.d3mons.compose.rememberSimulation
import io.hugouwu.d3mons.force.ForceNode
import io.hugouwu.d3mons.force.Forces
import io.hugouwu.d3mons.force.forceSimulation
import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.render.FixedWidthTextMeasurer
import io.hugouwu.d3mons.render.NodeId
import io.hugouwu.d3mons.render.Paint
import io.hugouwu.d3mons.render.Scene
import io.hugouwu.d3mons.render.Stroke
import io.hugouwu.d3mons.render.Style
import io.hugouwu.d3mons.render.TextMeasurer
import io.hugouwu.d3mons.render.TextStyle
import io.hugouwu.d3mons.render.scene

internal const val FORCE_WIDTH = 760.0
internal const val FORCE_HEIGHT = 620.0

private val groups = listOf("#4e79a7", "#f28e2b", "#59a14f").map { Color.parse(it)!! }
private val linkColor = Color.parse("#cbd5e1")!!
private val ink = Color.parse("#111827")!!
private val muted = Color.parse("#6b7280")!!

internal class DemoNode(
    val group: Int,
) : ForceNode()

internal class DemoGraph {
    val nodes: List<DemoNode> = List(96) { DemoNode(it % 3) }
    val links: List<Pair<Int, Int>> = buildList {
        for (index in nodes.indices) {
            add(index to (index + 3) % nodes.size)
            add(index to (index + 1) % nodes.size)
            if (index % 4 == 0) add(index to (index + 17) % nodes.size)
        }
    }
        .filter { it.first != it.second }
        .distinct()

    fun simulation() =
        forceSimulation(nodes).apply {
            force(
                "link",
                Forces.link(
                    nodes,
                    links,
                    { nodes[it.first] },
                    { nodes[it.second] },
                    distance = 26.0,
                ),
            )
            force("charge", Forces.manyBody(nodes, strength = -30.0, distanceMin = 3.0))
            force("collide", Forces.collide(nodes, radius = { 5.0 }, iterations = 2))
            force("center", Forces.center(nodes, FORCE_WIDTH / 2.0, FORCE_HEIGHT / 2.0))
            force("x", Forces.x(nodes, FORCE_WIDTH / 2.0, strength = 0.04))
            force("y", Forces.y(nodes, FORCE_HEIGHT / 2.0, strength = 0.04))
        }

    fun scene(
        hovered: NodeId? = null,
        frame: Int = 0,
        measurer: TextMeasurer = FixedWidthTextMeasurer(),
    ): Scene =
        scene(
            FORCE_WIDTH,
            FORCE_HEIGHT,
            measurer = measurer,
        ) {
            for ((a, b) in links) {
                line(
                    Point(nodes[a].x, nodes[a].y),
                    Point(nodes[b].x, nodes[b].y),
                    Style.stroked(linkColor, width = 1.0),
                )
            }
            for (node in nodes) {
                val id = NodeId(node.index.toLong())
                val highlight = id == hovered
                circle(
                    Point(node.x, node.y),
                    if (highlight) 7.0 else 4.5,
                    Style(
                        fill = Paint.Solid(groups[node.group]),
                        stroke =
                            if (highlight) Stroke(paint = Paint.Solid(ink), width = 1.5) else null,
                    ),
                    id = id,
                )
            }
            text(
                "force-directed graph · ${nodes.size} nodes · ${links.size} links · frame $frame",
                Point(16.0, 24.0),
                TextStyle(size = 11.0),
                color = muted,
            )
        }
}

@Composable
internal fun ForceGraphDemo() {
    val graph = remember { DemoGraph() }
    val simulation = remember(graph) { graph.simulation() }
    val frame = rememberSimulation(simulation)
    var hovered by remember { mutableStateOf<NodeId?>(null) }
    val textMeasurer = rememberTextMeasurer()
    val measurer = remember(textMeasurer) { ComposeTextMeasurer(textMeasurer) }
    val scene = remember(frame, hovered) { graph.scene(hovered, frame, measurer) }

    Chart(
        scene = scene,
        modifier = Modifier.size(FORCE_WIDTH.dp, FORCE_HEIGHT.dp),
        onHover = { hovered = it },
        onHit = { hovered = it },
    )
}
