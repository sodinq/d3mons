# d3mons

A general-purpose data visualization toolkit for Kotlin, inspired by [d3](https://github.com/d3).

d3 is two halves: a set of small, composable **math** libraries (scales, shapes, layouts, projections) and a **DOM** layer (selections, transitions, events). The math is excellent, portable and worth keeping. The DOM layer is not portable — and on Kotlin targets there is no DOM to begin with.

d3mons keeps the math and replaces the DOM with an immutable **scene**: a value tree of paths, text and paint. Any renderer can draw a scene — Skia via Skiko, Compose's `DrawScope`, or SVG text. That is what makes it usable both inside Compose and outside it.

## Status

**Early implementation.** The core spine exists and is tested: values in, a scene out, SVG on the other side. No Compose or Skiko backend yet, no shape generators or axes yet.

Coordinates are `io.hugouwu.d3mons:d3mons-<module>`, sources are in `commonMain`, and the only published target is JVM for now.

| Module | What works today |
|---|---|
| `d3mons-geometry` | `Point`, `Rect`, `Affine`, immutable `Path` over five verbs, `PathSink`, circle/rect builders, containment |
| `d3mons-array` | `Extent`, `extent`, and d3's `ticks` / `tickIncrement` / `nice` algorithms |
| `d3mons-color` | 8-bit sRGB `Color`, hex and `rgb()`/`rgba()` parsing, RGB/HSL/OKLab/OKLCH conversions |
| `d3mons-format` | d3's number format language: `,.2f`, `$,.2f`, `.3s`, `,.3s`, `#x`, `~g`, SI prefixes, grouping, padding |
| `d3mons-interpolate` | numbers, round, RGB/HSL/OKLab/OKLCH colours, lists, piecewise ramps, discrete steps, numbers-in-strings |
| `d3mons-time` | UTC intervals (second…year) with floor/ceil/round/offset/range/count/every, calendar ticks, strftime-style formatting |
| `d3mons-hierarchy` | `hierarchy` (sum, sort, leaves, each), `treemap` with squarify/resquarify, `tree`, `cluster`, `partition`, `stratify`, `pack`, padding and rounding |
| `d3mons-dsv` | CSV/TSV reader and writer: quoted cells, embedded delimiters, BOM, CRLF |
| `d3mons-random` | d3-random's LCG plus uniform, int, normal, log-normal, exponential, Irwin–Hall and Bates; fixed-seed by default |
| `d3mons-motion` | easings (quad, cubic, sin, exp, circle, bounce, back, elastic), `Tween`, `Keyframes`; the host owns the clock |
| `d3mons-force` | `forceSimulation` with link, many-body (exact pairwise), collide, center, x/y and radial forces; pinned nodes |
| `d3mons-quadtree` | `quadtree` with add/cover/extent, depth-first `visit`, post-order `visitAfter` and best-first `find` |
| `d3mons-interact` | zoom transform math (scale about a point, pan, fit, limits), brush state and drag deltas — no listeners |
| `d3mons-chord` | chord layout from a matrix (padding, transpose, sort hooks) and `Ribbons` path generation |
| `d3mons-sankey` | Sankey layout: columns by depth, heights by value, collision-relaxed link breadths, four align modes |
| `d3mons-delaunay` | Delaunay triangulation (Bowyer-Watson), convex hull, ind/
eighbors, and bounds-clipped Voronoi cells |
| `d3mons-scale` | `linear` (invert, clamp, nice, ticks) and `band` (padding, align, step, bandwidth, nearest) |
| `d3mons-shape` | `line`, `area`, `arc`, `pie`, `symbol`, `stack`; curves: linear, step×3, basis, cardinal, catmull-rom, monotone x/y, natural |
| `d3mons-axis` | bottom/top/left/right axes over continuous and band scales: ticks, formatters, labels, sizing |
| `d3mons-render` | `Scene`, nodes, fill/stroke/paint, text layout against an injected `TextMeasurer`, hit index, `scene { }` DSL |
| `d3mons-backend-svg` | Deterministic SVG serialisation: paths, text, groups, clips, gradients |
| `d3mons-backend-skiko` | Skia canvas replay, Skia text measurer, PNG export (`png`, `writePng`), host-scaled raster |
| `d3mons-compose` | `Chart(scene)` on every Compose target: `DrawScope` replay, Compose text measurer, hover/tap resolved through `HitIndex` |

Every ported module is checked against the real thing: `tools/parity` generates committed fixtures from d3 (and from culori for the OKLab/OKLCH spaces d3 does not have), and the JVM test suite asserts agreement — 880 format cases, 216 interpolate cases, 102 time cases, 24 colour-conversion cases, 83 shape cases, 60 delaunay cases, 25 contour cases. Four whole charts are serialised to SVG and diffed against committed goldens under `backend-svg/src/jvmTest/resources/golden`.

Next, in order: motion (easings, tween, frame driver), then `force`/`quadtree`/`random` and the remaining layouts.

## Shape of the library

The seam is a value, not an interface. Everything upstream is portable math; everything downstream is a renderer adapter:

``
scales · shapes · layouts · projections · colour
                    │
                    ▼
                  Scene                        immutable: nodes, paint, hit index
                    │
      ┌─────────────┼─────────────┐
      ▼             ▼             ▼
backend-svg   backend-compose  backend-skiko
``

``kotlin
val x = Scales.linear(Extent(0.0, 10.0), Extent(0.0, 640.0))
val y = Scales.linear(Extent(0.0, 100.0), Extent(320.0, 0.0)).nice(5)

val chart = scene(640.0, 320.0, background = Paint.Solid(Color.White)) {
    path(
        path { moveTo(x(0.0), y(0.0)); lineTo(x(10.0), y(100.0)) },
        Style.stroked(Color.parse("#3b82f6")!!, width = 2.0),
    )
    text("d3mons", Point(12.0, 24.0), TextStyle(size = 14.0))
}

val svg: String = Svg.serialize(chart)
``

Because the scene is a value, a chart can be asserted without pixels: node counts, path verbs, text baselines and hit regions are all data.

## Building

``bash
./gradlew build          # compiles, runs tests and the ktfmt check
./gradlew allTests       # tests only
./gradlew ktfmtFormat    # reformat sources (ktfmt, Kotlin style)

# regenerate the parity fixtures (needs Node; writes committed TSV files)
cd tools/parity && npm install && npm run generate
``

Needs a JDK 21 toolchain (any newer launcher works). The wrapper pins Gradle 9.8.2; Kotlin 2.4.21 is in `gradle/libs.versions.toml`. Publishing is not configured yet.

## Examples

``bash
./gradlew :examples:run
``

That writes six charts as both SVG and PNG, plus the US-population treemap, to `examples/build/preview/`. The animated version runs in the Compose app:

``bash
./gradlew :examples-compose:run
``

A desktop Compose window with two screens — the population treemap and a live force-directed graph. On the treemap side, play/pause and a decade slider drive `withFrameNanos`; each frame interpolates between two pre-laid-out decades, and hovering a state outlines it via `scene.hitIndex`. `./gradlew :examples-compose:renderPreview` renders the same composable headlessly to `build/preview/population-compose.png`.

## Who this is for

- Kotlin/Compose apps that need charts, maps or diagrams that no chart framework will give them.
- People who already know d3 and want the same decomposition in Kotlin.
- Anyone who needs the same visualization on screen, in an SVG file, and in a test.

## What it is not

Not a chart framework, not a grammar of graphics, not a DOM/CSS engine, not a data loader, and not a text layout engine. Richer layers can be built on top; they will not be built into the core.

## License

Apache License 2.0 — see [LICENSE](LICENSE).
