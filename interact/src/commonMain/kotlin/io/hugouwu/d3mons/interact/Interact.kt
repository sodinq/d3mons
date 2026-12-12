package io.hugouwu.d3mons.interact

import io.hugouwu.d3mons.geometry.Affine
import io.hugouwu.d3mons.geometry.Point
import io.hugouwu.d3mons.geometry.Rect
import kotlin.math.min

/** A pan/zoom transform: `screen = k × world + (tx, ty)`. */
public data class ZoomTransform(
    public val k: Double = 1.0,
    public val tx: Double = 0.0,
    public val ty: Double = 0.0,
) {
    init {
        require(k > 0.0 && k.isFinite()) { "k must be positive and finite, was $k" }
        require(tx.isFinite() && ty.isFinite()) { "translation must be finite, was ($tx, $ty)" }
    }

    public fun apply(point: Point): Point = Point(k * point.x + tx, k * point.y + ty)

    public fun invert(point: Point): Point = Point((point.x - tx) / k, (point.y - ty) / k)

    public val affine: Affine
        get() = Affine(k, 0.0, 0.0, k, tx, ty)

    public companion object {
        public val Identity: ZoomTransform = ZoomTransform()
    }
}

/**
 * Zoom bounds: a `k` range plus optional viewport and translation extents.
 *
 * The translation constraint is the simple one: the transformed viewport may not leave
 * [translateExtent]. d3's constraint also varies with `k`; this is the version most charts want.
 */
public data class ZoomLimits(
    public val minK: Double = 0.0,
    public val maxK: Double = Double.POSITIVE_INFINITY,
    public val viewport: Rect? = null,
    public val translateExtent: Rect? = null,
)

/** Zoom math as pure functions: the host turns wheel, drag and pinch into these calls. */
public object Zooms {
    /** Scales around [at], keeping the world point under the pointer fixed. */
    public fun scaleAt(
        transform: ZoomTransform,
        factor: Double,
        at: Point,
        limits: ZoomLimits = ZoomLimits(),
    ): ZoomTransform {
        require(factor > 0.0) { "factor must be positive, was $factor" }
        val k = (transform.k * factor).coerceIn(limits.minK, limits.maxK)
        val ratio = k / transform.k
        val next =
            ZoomTransform(
                k = k,
                tx = at.x - (at.x - transform.tx) * ratio,
                ty = at.y - (at.y - transform.ty) * ratio,
            )
        return constrain(next, limits)
    }

    /** Pans by a screen-space delta. */
    public fun translate(
        transform: ZoomTransform,
        dx: Double,
        dy: Double,
        limits: ZoomLimits = ZoomLimits(),
    ): ZoomTransform =
        constrain(transform.copy(tx = transform.tx + dx, ty = transform.ty + dy), limits)

    /** Fits [content] inside [viewport], preserving aspect, then optionally constrains it. */
    public fun fit(
        content: Rect,
        viewport: Rect,
        limits: ZoomLimits = ZoomLimits(),
    ): ZoomTransform {
        require(content.width > 0.0 && content.height > 0.0) { "content must have positive size" }
        val k =
            min(viewport.width / content.width, viewport.height / content.height)
                .coerceIn(limits.minK, limits.maxK)
        val tx = viewport.left + (viewport.width - k * content.width) / 2.0 - k * content.left
        val ty = viewport.top + (viewport.height - k * content.height) / 2.0 - k * content.top
        return constrain(ZoomTransform(k, tx, ty), limits)
    }

    private fun constrain(
        transform: ZoomTransform,
        limits: ZoomLimits,
    ): ZoomTransform {
        val viewport = limits.viewport ?: return transform
        val extent = limits.translateExtent ?: return transform
        val width = viewport.width * transform.k
        val height = viewport.height * transform.k
        val minTx = extent.left
        val maxTx = extent.right - width
        val minTy = extent.top
        val maxTy = extent.bottom - height
        val tx = if (minTx <= maxTx) transform.tx.coerceIn(minTx, maxTx) else (minTx + maxTx) / 2.0
        val ty = if (minTy <= maxTy) transform.ty.coerceIn(minTy, maxTy) else (minTy + maxTy) / 2.0
        return transform.copy(tx = tx, ty = ty)
    }
}

/** A brush gesture's two corners, in screen space. */
public data class BrushState(
    public val start: Point? = null,
    public val current: Point? = null,
) {
    /** The normalized selection rectangle, or null when nothing is being brushed. */
    public val selection: Rect?
        get() {
            val a = start ?: return null
            val b = current ?: return null
            return Rect(min(a.x, b.x), min(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
        }

    public companion object {
        public val Empty: BrushState = BrushState()
    }
}

/** Brush math: clamp a pointer to the extent, then let [BrushState] normalize the rectangle. */
public object Brushes {
    public fun begin(point: Point): BrushState = BrushState(point, point)

    public fun move(
        state: BrushState,
        point: Point,
        extent: Rect? = null,
    ): BrushState {
        val clamped = extent?.let { rect -> clamp(point, rect) } ?: point
        return state.copy(current = clamped)
    }

    public fun clear(): BrushState = BrushState.Empty

    private fun clamp(
        point: Point,
        extent: Rect,
    ): Point =
        Point(
            point.x.coerceIn(extent.left, extent.right),
            point.y.coerceIn(extent.top, extent.bottom),
        )
}

/** A drag in progress: where it started and the subject being moved. */
public data class DragState(
    public val subject: Point,
    public val start: Point,
) {
    /** Displacement from the gesture start to [current]. */
    public fun delta(current: Point): Point = Point(current.x - start.x, current.y - start.y)

    /** Where the subject should be drawn at [current]. */
    public fun moved(current: Point): Point = subject + delta(current)
}

/** Drag math; the subject is whatever the host attached to the gesture. */
public object Drags {
    public fun begin(
        subject: Point,
        at: Point,
    ): DragState = DragState(subject, at)
}
