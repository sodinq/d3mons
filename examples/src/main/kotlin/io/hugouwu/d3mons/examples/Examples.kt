package io.hugouwu.d3mons.examples

import io.hugouwu.d3mons.array.Extent
import io.hugouwu.d3mons.axis.Axes
import io.hugouwu.d3mons.axis.AxisStyle
import io.hugouwu.d3mons.axis.axis
import io.hugouwu.d3mons.chord.Ribbons
import io.hugouwu.d3mons.chord.chords
import io.hugouwu.d3mons.color.Color
import io.hugouwu.d3mons.contour.Contour
import io.hugouwu.d3mons.contour.contourDensity
import io.hugouwu.d3mons.delaunay.delaunay
import io.hugouwu.d3mons.format.Formats
import io.hugouwu.d3mons.geometry.Affine
import io.hugouwu.d3mons.geometry.PathBuilder
import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.geometry.Rect
import io.hugouwu.d3mons.interpolate.ColorSpace
import io.hugouwu.d3mons.interpolate.Interpolators
import io.hugouwu.d3mons.render.Anchor
import io.hugouwu.d3mons.render.Paint
import io.hugouwu.d3mons.render.Scene
import io.hugouwu.d3mons.render.SceneScope
import io.hugouwu.d3mons.render.Stop
import io.hugouwu.d3mons.render.Stroke
import io.hugouwu.d3mons.render.Style
import io.hugouwu.d3mons.render.TextStyle
import io.hugouwu.d3mons.render.scene
import io.hugouwu.d3mons.sankey.SankeyAlign
import io.hugouwu.d3mons.sankey.sankey
import io.hugouwu.d3mons.scale.Scales
import io.hugouwu.d3mons.shape.Curves
import io.hugouwu.d3mons.shape.Shapes
import io.hugouwu.d3mons.shape.StackOffset
import io.hugouwu.d3mons.skiko.SkiaBackend
import io.hugouwu.d3mons.svg.Svg
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val WIDTH = 720.0
private const val HEIGHT = 380.0

private val palette =
    listOf("#4e79a7", "#f28e2b", "#e15759", "#76b7b2", "#59a14f", "#edc948").map {
        Color.parse(it)!!
    }

private val ink = Color.parse("#111827")!!
private val muted = Color.parse("#6b7280")!!
private val grid = Color.parse("#e5e7eb")!!
private val titleStyle = TextStyle(size = 16.0, weight = 600)
private val axisStyle =
    AxisStyle(color = muted, text = TextStyle(size = 11.0), tickSize = 5.0, tickPadding = 6.0)
private val months =
    listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

fun main(args: Array<String>) {
    val output = File(args.firstOrNull() ?: "build/preview").apply { mkdirs() }
    val charts =
        listOf(
            "line" to lineChart(),
            "bars" to barChart(),
            "scatter" to scatterChart(),
            "donut" to donutChart(),
            "stacked" to stackedChart(),
            "palettes" to paletteChart(),
            "chord" to chordChart(),
            "sankey" to sankeyChart(),
            "voronoi" to voronoiChart(),
            "density" to densityChart(),
        )

    for ((name, scene) in charts) {
        File(output, "$name.svg").writeText(Svg.serialize(scene))
        SkiaBackend.writePng(scene, File(output, "$name.png"), scale = 2.0f)
    }
    File(output, "index.html").writeText(indexPage(charts.map { it.first }))

    println("wrote ${charts.size} charts to ${output.absolutePath}")
    renderPopulation(output)
    println("open ${File(output, "index.html").absolutePath}")
}

private fun chart(
    title: String,
    subtitle: String,
    build: SceneScope.() -> Unit,
): Scene =
    scene(
        WIDTH,
        HEIGHT,
        measurer = io.hugouwu.d3mons.skiko.SkiaTextMeasurer(),
    ) {
        text(title, Point(24.0, 30.0), titleStyle, color = ink)
        text(subtitle, Point(24.0, 48.0), TextStyle(size = 11.0), color = muted)
        build()
    }

private fun lineChart(): Scene {
    val values = listOf(4.1, 5.6, 9.2, 13.4, 17.9, 21.3, 23.8, 23.1, 19.4, 13.8, 8.2, 4.9)
    val x = Scales.band(months, Extent(64.0, 688.0))
    val y = Scales.linear(Extent(0.0, 25.0), Extent(300.0, 72.0)).nice(5)
    fun px(index: Int): Double = x(months[index]) + x.bandwidth / 2.0
    val indices = months.indices.toList()

    return chart("Mean temperature", "synthetic monthly means, monotone-x curve") {
        for (tick in y.ticks(5)) {
            line(Point(64.0, y(tick)), Point(688.0, y(tick)), Style.stroked(grid))
        }
        path(
            Shapes.area(indices)
                .x0 { px(it) }
                .x1 { px(it) }
                .y0 { y(0.0) }
                .y1 { y(values[it]) }
                .curve(Curves.monotoneX)
                .toPath(),
            Style(
                fill =
                    Paint.LinearGradient(
                        stops =
                            listOf(
                                Stop(0.0, palette[0].withAlpha(0.45)),
                                Stop(1.0, palette[0].withAlpha(0.02)),
                            ),
                        from = Point(0.0, 72.0),
                        to = Point(0.0, 300.0),
                    ),
            ),
        )
        path(
            Shapes.line(indices).x { px(it) }.y { y(values[it]) }.curve(Curves.monotoneX).toPath(),
            Style.stroked(palette[0], width = 2.5),
        )
        for (index in indices) {
            circle(Point(px(index), y(values[index])), 3.5, Style.filled(palette[0]))
            text(
                Formats.number(".1f")(values[index]) + "°",
                Point(px(index), y(values[index]) - 12.0),
                TextStyle(size = 10.0),
                Anchor.Middle,
                muted,
            )
        }
        axis(Axes.bottom(x).style(axisStyle), at = 300.0)
        axis(Axes.left(y).ticks(5).style(axisStyle), at = 64.0)
    }
}

private fun barChart(): Scene {
    val data =
        listOf("Alpha" to 42.0, "Beta" to 68.0, "Gamma" to 51.0, "Delta" to 84.0, "Epsilon" to 37.0)
    val x = Scales.band(data.map { it.first }, Extent(64.0, 688.0)).padding(0.35)
    val y = Scales.linear(Extent(0.0, 100.0), Extent(300.0, 72.0))

    return chart("Quarterly revenue", "band scale, one colour per category") {
        for (tick in y.ticks(5)) {
            line(Point(64.0, y(tick)), Point(688.0, y(tick)), Style.stroked(grid))
        }
        data.forEachIndexed { index, (category, value) ->
            rect(
                Rect.of(x(category), y(value), x.bandwidth, y(0.0) - y(value)),
                Style.filled(palette[index % palette.size]),
            )
            text(
                Formats.number(",d")(value),
                Point(x(category) + x.bandwidth / 2.0, y(value) - 10.0),
                TextStyle(size = 11.0),
                Anchor.Middle,
                ink,
            )
        }
        axis(Axes.bottom(x).style(axisStyle), at = 300.0)
        axis(Axes.left(y).ticks(5).style(axisStyle), at = 64.0)
    }
}

private fun scatterChart(): Scene {
    val points =
        (0 until 40).map { index ->
            val t = index.toDouble()
            Triple(
                12.0 + (t * 2.1 + 9.0 * kotlin.math.sin(t * 0.7)) % 84.0,
                15.0 + (t * 1.7 + 11.0 * kotlin.math.cos(t * 0.45)) % 78.0,
                if (index % 3 == 0) 1 else 0,
            )
        }
    val x = Scales.linear(Extent(0.0, 100.0), Extent(64.0, 688.0))
    val y = Scales.linear(Extent(0.0, 100.0), Extent(300.0, 72.0))

    return chart("Scatter", "linear scales, two series, size by value") {
        for (tick in y.ticks(5)) {
            line(Point(64.0, y(tick)), Point(688.0, y(tick)), Style.stroked(grid))
        }
        for ((px, py, group) in points) {
            circle(
                Point(x(px), y(py)),
                3.0 + group * 1.5,
                Style.filled(if (group == 1) palette[1] else palette[0]).copy(opacity = 0.85),
            )
        }
        axis(Axes.bottom(x).ticks(5).style(axisStyle), at = 300.0)
        axis(Axes.left(y).ticks(5).style(axisStyle), at = 64.0)
    }
}

private fun donutChart(): Scene {
    val data =
        listOf(
            "Direct" to 38.0,
            "Search" to 27.0,
            "Social" to 19.0,
            "Referral" to 11.0,
            "Email" to 5.0,
        )
    val slices = Shapes.pie(data).value { it.second }.padAngle(0.03).generate()
    val arc = Shapes.arc().innerRadius(56.0).outerRadius(104.0)
    val total = data.sumOf { it.second }

    return chart("Traffic sources", "pie + arc, padded slices") {
        group(groupTransform = Affine.translate(210.0, 190.0)) {
            slices.forEachIndexed { index, slice ->
                path(
                    arc.startAngle(slice.startAngle).endAngle(slice.endAngle).toPath(),
                    Style.filled(palette[index % palette.size]),
                )
            }
        }
        data.forEachIndexed { index, (label, value) ->
            val top = 96.0 + index * 34.0
            rect(
                Rect.of(400.0, top - 10.0, 12.0, 12.0),
                Style.filled(palette[index % palette.size]),
            )
            text(label, Point(422.0, top), TextStyle(size = 12.0), color = ink)
            text(
                "${Formats.number(".0f")(value)} · ${Formats.number(".0%")(value / total)}",
                Point(680.0, top),
                TextStyle(size = 12.0),
                Anchor.End,
                muted,
            )
        }
    }
}

private fun stackedChart(): Scene {
    val series =
        mapOf(
            "Solar" to listOf(2.0, 3.0, 5.5, 9.0, 13.0, 16.0, 17.5, 15.0, 10.5, 6.0, 3.0, 2.0),
            "Wind" to listOf(8.0, 7.5, 6.0, 4.5, 3.5, 3.0, 3.2, 4.0, 5.5, 7.0, 8.5, 9.0),
            "Hydro" to listOf(4.0, 4.2, 4.5, 4.8, 4.4, 3.8, 3.4, 3.2, 3.6, 4.0, 4.1, 4.3),
        )
    val keys = series.keys.toList()
    val totals = months.indices.map { month -> keys.sumOf { series.getValue(it)[month] } }
    val x = Scales.band(months, Extent(64.0, 688.0))
    val y = Scales.linear(Extent(0.0, totals.max()), Extent(300.0, 72.0)).nice(5)
    fun px(index: Int): Double = x(months[index]) + x.bandwidth / 2.0
    val stacked =
        Shapes.stack(keys) { month: Int, key: String -> series.getValue(key)[month] }
            .offset(StackOffset.None)
            .generate(months.indices.toList())
    val indices = months.indices.toList()

    return chart("Generation mix", "stacked areas, y0/y1 from the stack layout") {
        for (tick in y.ticks(5)) {
            line(Point(64.0, y(tick)), Point(688.0, y(tick)), Style.stroked(grid))
        }
        stacked.forEachIndexed { index, seriesData ->
            path(
                Shapes.area(indices)
                    .x0 { px(it) }
                    .x1 { px(it) }
                    .y0 { y(seriesData.spans[it].y0) }
                    .y1 { y(seriesData.spans[it].y1) }
                    .curve(Curves.monotoneX)
                    .toPath(),
                Style.filled(palette[index % palette.size].withAlpha(0.85)),
            )
        }
        axis(Axes.bottom(x).style(axisStyle), at = 300.0)
        axis(Axes.left(y).ticks(5).style(axisStyle), at = 64.0)
        keys.forEachIndexed { index, key ->
            val left = 400.0 + index * 108.0
            rect(Rect.of(left, 322.0, 10.0, 10.0), Style.filled(palette[index % palette.size]))
            text(key, Point(left + 16.0, 331.0), TextStyle(size = 11.0), color = muted)
        }
    }
}

private fun paletteChart(): Scene {
    val stops = listOf("#1e3a8a", "#10b981", "#fde047").map { Color.parse(it)!! }
    val rows =
        listOf("sRGB" to ColorSpace.Rgb, "OKLab" to ColorSpace.Oklab, "OKLCH" to ColorSpace.Oklch)
    val steps = 48
    val left = 96.0
    val width = (688.0 - left) / steps
    val height = 34.0

    return chart("Interpolation space", "same blue → green → yellow stops, three colour spaces") {
        rows.forEachIndexed { rowIndex, (label, space) ->
            val interpolate = Interpolators.piecewise(stops, space)
            val top = 86.0 + rowIndex * 62.0
            text(label, Point(24.0, top + height / 2.0 + 4.0), TextStyle(size = 12.0), color = ink)
            for (step in 0 until steps) {
                val t = (step + 0.5) / steps
                rect(
                    Rect.of(left + step * width, top, width + 0.5, height),
                    Style.filled(interpolate(t)),
                )
            }
            text("0.0", Point(left, top + height + 13.0), TextStyle(size = 10.0), color = muted)
            text(
                "1.0",
                Point(left + steps * width, top + height + 13.0),
                TextStyle(size = 10.0),
                Anchor.End,
                muted,
            )
        }
        text(
            "Midpoints differ: RGB darkens, OKLab and OKLCH keep lightness.",
            Point(24.0, 340.0),
            TextStyle(size = 11.0),
            color = muted,
        )
    }
}

private fun chordChart(): Scene {
    val matrix =
        listOf(
            listOf(11975.0, 5871.0, 8916.0, 2868.0),
            listOf(1951.0, 10048.0, 2060.0, 6171.0),
            listOf(8010.0, 16145.0, 8090.0, 8045.0),
            listOf(1013.0, 990.0, 9404.0, 6907.0),
        )
    val names = listOf("A", "B", "C", "D")
    val layout = chords().padAngle(0.04).layout(matrix)
    val outer = 104.0
    val inner = 96.0

    return chart("Chord", "matrix to chord layout, ribbons as paths") {
        group(groupTransform = Affine.translate(360.0, 190.0)) {
            for (link in layout.chords) {
                path(
                    Ribbons.path(link, sourceRadius = inner, targetRadius = inner, padAngle = 0.04),
                    Style.filled(palette[link.source.index % palette.size].withAlpha(0.55)),
                )
            }
            layout.groups.forEachIndexed { index, group ->
                path(
                    Shapes.arc()
                        .innerRadius(inner)
                        .outerRadius(outer)
                        .startAngle(group.startAngle)
                        .endAngle(group.endAngle)
                        .padAngle(0.005)
                        .toPath(),
                    Style.filled(palette[index % palette.size]),
                )
                val middle = (group.startAngle + group.endAngle) / 2.0 - PI / 2.0
                val radius = outer + 13.0
                text(
                    names[index],
                    Point(cos(middle) * radius, sin(middle) * radius),
                    TextStyle(size = 11.0),
                    Anchor.Middle,
                    ink,
                )
            }
        }
    }
}

private fun sankeyChart(): Scene {
    val names = listOf("A", "B", "C", "D", "E")
    val links = listOf(0 to 1, 0 to 2, 1 to 3, 1 to 4, 2 to 3, 2 to 4)
    val values = listOf(10.0, 5.0, 8.0, 2.0, 1.0, 4.0)
    val graph =
        sankey<String>()
            .size(560.0, 260.0)
            .nodeWidth(18.0)
            .nodePadding(18.0)
            .align(SankeyAlign.Justify)
            .layout(names, links) { values[it] }

    return chart("Sankey", "flows through nodes, relaxed over six iterations") {
        group(groupTransform = Affine.translate(80.0, 50.0)) {
            for ((index, link) in graph.links.withIndex()) {
                val source = link.source
                val target = link.target
                val middle = (source.x1 + target.x0) / 2.0
                val ribbon =
                    io.hugouwu.d3mons.geometry.path {
                        moveTo(source.x1, link.y0 - link.width / 2.0)
                        cubicTo(
                            middle,
                            link.y0 - link.width / 2.0,
                            middle,
                            link.y1 - link.width / 2.0,
                            target.x0,
                            link.y1 - link.width / 2.0,
                        )
                        lineTo(target.x0, link.y1 + link.width / 2.0)
                        cubicTo(
                            middle,
                            link.y1 + link.width / 2.0,
                            middle,
                            link.y0 + link.width / 2.0,
                            source.x1,
                            link.y0 + link.width / 2.0,
                        )
                        close()
                    }
                path(ribbon, Style.filled(palette[index % palette.size].withAlpha(0.45)))
            }
            for (node in graph.nodes) {
                rect(
                    Rect(node.x0, node.y0, node.x1, node.y1),
                    Style.filled(palette[node.index % palette.size]),
                )
                text(
                    names[node.index],
                    Point(node.x1 + 6.0, (node.y0 + node.y1) / 2.0 + 4.0),
                    TextStyle(size = 11.0),
                    color = ink,
                )
            }
        }
    }
}

private fun voronoiChart(): Scene {
    val points =
        List(90) { index ->
            val t = index.toDouble()
            Point(
                70.0 + ((t * 97.31) % 560.0),
                90.0 + ((t * t * 41.7 + t * 23.0) % 240.0),
            )
        }
    val diagram = delaunay(points, { it.x }, { it.y }).voronoi(Rect(60.0, 76.0, 660.0, 344.0))

    return chart("Voronoi", "triangulation of 90 sites, cells clipped to the frame") {
        for ((index, cell) in diagram.cells.withIndex()) {
            if (cell.isEmpty()) continue
            val color = palette[index % palette.size]
            val shell = PathBuilder().apply { diagram.renderCell(index, this) }.build()
            path(
                shell,
                Style(
                    fill = Paint.Solid(color.withAlpha(0.14)),
                    stroke = Stroke(Paint.Solid(color), 1.0),
                ),
            )
        }
        for (point in points) circle(point, 2.2, Style.filled(ink))
    }
}

private fun densityChart(): Scene {
    val centers = listOf(Point(150.0, 90.0), Point(320.0, 180.0), Point(470.0, 100.0))
    val points =
        List(240) { index ->
            val center = centers[index % 3]
            val radius = 12.0 + (index * 7) % 60
            val angle = index * 0.9
            Point(center.x + radius * cos(angle), center.y + radius * sin(angle))
        }
    val contours: List<Contour> =
        contourDensity<Point>({ it.x }, { it.y }).size(600.0, 268.0).bandwidth(24.0).thresholds(10)(
            points,
        )

    return chart("Density", "contourDensity over 240 points, ten thresholds") {
        group(groupTransform = Affine.translate(60.0, 76.0)) {
            contours.forEachIndexed { index, contour ->
                val shell = PathBuilder().apply { contour.render(this) }.build()
                path(shell, Style(fill = Paint.Solid(palette[2].withAlpha(0.08 + index * 0.06))))
            }
        }
    }
}

private fun indexPage(names: List<String>): String {
    val cards =
        names.joinToString("\n") { name ->
            """
            <figure>
              <img src="$name.svg" alt="$name chart">
              <figcaption>${name.replaceFirstChar { it.uppercase() }}</figcaption>
            </figure>
            """
                .trimIndent()
        }
    return """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <title>d3mons examples</title>
          <style>
            :root { color-scheme: light; }
            body { margin: 0; padding: 32px; background: #f8fafc; font: 14px/1.5 system-ui, sans-serif; color: #111827; }
            h1 { margin: 0 0 4px; font-size: 22px; }
            p.lede { margin: 0 0 28px; color: #6b7280; }
            main { display: grid; gap: 24px; grid-template-columns: repeat(auto-fit, minmax(520px, 1fr)); }
            figure { margin: 0; background: #fff; border: 1px solid #e5e7eb; border-radius: 10px; padding: 12px; }
            img { width: 100%; height: auto; display: block; }
            figcaption { margin-top: 8px; color: #6b7280; font-size: 12px; }
          </style>
        </head>
        <body>
          <h1>d3mons examples</h1>
2          <main>
        $cards
          </main>
        </body>
        </html>
    """
        .trimIndent()
}
