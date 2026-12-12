package io.hugouwu.d3mons.examples.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.hugouwu.d3mons.compose.Chart
import io.hugouwu.d3mons.compose.ComposeTextMeasurer
import io.hugouwu.d3mons.samples.loadCensus
import io.hugouwu.d3mons.samples.populationScene
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

private const val WIDTH = 700.0
private const val HEIGHT = 700.0

/**
 * Renders the same composables the window shows, headlessly, so CI and the docs can see the Compose
 * output without a display.
 */
fun main() {
    write(populationPreview(), "population-compose.png")
    write(forcePreview(), "force-compose.png")
}

private fun populationPreview(): Image {
    val data = loadCensus(WIDTH, HEIGHT)
    val frames = data.frames()
    return renderComposeScene(width = 740, height = 820) {
        MaterialTheme {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "US population by state, 1790–1990",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "1990 · d3mons-hierarchy treemap, resquarified, rendered by Compose",
                    style = MaterialTheme.typography.bodySmall,
                )
                PopulationPreviewChart(data, frames.last())
            }
        }
    }
}

private fun forcePreview(): Image {
    val graph = DemoGraph()
    val simulation = graph.simulation()
    repeat(220) { simulation.tick() }
    return renderComposeScene(width = 800, height = 690) {
        MaterialTheme {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Force-directed graph", style = MaterialTheme.typography.titleMedium)
                Text(
                    "96 nodes, ${graph.links.size} links — forceSimulation stepped from the Compose clock",
                    style = MaterialTheme.typography.bodySmall,
                )
                ForcePreviewChart(graph)
            }
        }
    }
}

private fun write(
    image: Image,
    name: String,
) {
    val output = File("build/preview/$name")
    output.parentFile?.mkdirs()
    val bytes = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("could not encode PNG")
    output.writeBytes(bytes)
    println("wrote ${output.absolutePath} (${bytes.size} bytes)")
}

@Composable
private fun PopulationPreviewChart(
    data: io.hugouwu.d3mons.samples.CensusData,
    frame: io.hugouwu.d3mons.samples.TreemapFrame,
) {
    val textMeasurer = rememberTextMeasurer()
    val measurer = remember(textMeasurer) { ComposeTextMeasurer(textMeasurer) }
    val scene = remember(frame) { populationScene(data, frame, measurer) }
    Chart(scene = scene, modifier = Modifier.size(scene.width.dp, scene.height.dp))
}

@Composable
private fun ForcePreviewChart(graph: DemoGraph) {
    val textMeasurer = rememberTextMeasurer()
    val measurer = remember(textMeasurer) { ComposeTextMeasurer(textMeasurer) }
    val scene = remember(graph) { graph.scene(frame = 220, measurer = measurer) }
    Chart(scene = scene, modifier = Modifier.size(scene.width.dp, scene.height.dp))
}
