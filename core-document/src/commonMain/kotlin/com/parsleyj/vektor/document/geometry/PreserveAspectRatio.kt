package com.parsleyj.vektor.document.geometry

/**
 * The ten alignment keywords of the SVG `preserveAspectRatio` attribute.
 *
 * [NONE] disables aspect-ratio preservation entirely; [viewBoxFit] applies
 * independent X and Y scale factors so the viewBox stretches to fill the canvas
 * exactly. The remaining nine values encode the anchor point used when the
 * uniform scale leaves empty space ([MeetOrSlice.MEET]) or overflows
 * ([MeetOrSlice.SLICE]): the first component names the horizontal anchor
 * (`XMIN` / `XMID` / `XMAX`) and the second names the vertical anchor
 * (`YMIN` / `YMID` / `YMAX`).
 *
 * Named `ParAlignment` rather than `Alignment` to avoid a name collision with
 * `androidx.compose.ui.Alignment` in the downstream `:vektor-compose` adapter.
 */
public enum class ParAlignment {
    /** No aspect-ratio preservation; stretch each axis independently (`none`). */
    NONE,

    /** Align min-x / min-y — top-left (`xMinYMin`). */
    XMIN_YMIN,

    /** Center x / align min-y — top-center (`xMidYMin`). */
    XMID_YMIN,

    /** Align max-x / min-y — top-right (`xMaxYMin`). */
    XMAX_YMIN,

    /** Align min-x / center y — mid-left (`xMinYMid`). */
    XMIN_YMID,

    /** Center x / center y — centered (`xMidYMid`); the SVG default. */
    XMID_YMID,

    /** Align max-x / center y — mid-right (`xMaxYMid`). */
    XMAX_YMID,

    /** Align min-x / max-y — bottom-left (`xMinYMax`). */
    XMIN_YMAX,

    /** Center x / align max-y — bottom-center (`xMidYMax`). */
    XMID_YMAX,

    /** Align max-x / max-y — bottom-right (`xMaxYMax`). */
    XMAX_YMAX,
}

/**
 * Controls how the uniform scale factor is chosen when the viewBox and canvas
 * aspect ratios differ (ignored when [ParAlignment.NONE] is in effect).
 *
 * [MEET] picks `min(scaleX, scaleY)` — the viewBox fits entirely within the
 * canvas; empty bands may appear on two sides (letterbox / pillarbox).
 * [SLICE] picks `max(scaleX, scaleY)` — the canvas is covered completely;
 * the viewBox content that falls outside the canvas boundary is clipped.
 */
public enum class MeetOrSlice {
    /** Fit the viewBox entirely inside the canvas (min scale); may letterbox/pillarbox. */
    MEET,

    /** Cover the canvas entirely (max scale); overflowing content is clipped. */
    SLICE,
}

/**
 * The parsed value of the SVG `preserveAspectRatio` attribute: the
 * [align] anchor and the [meetOrSlice] scale-factor selection rule that
 * together fully determine how a viewBox is fitted into its canvas by [viewBoxFit].
 *
 * When [align] is [ParAlignment.NONE], [meetOrSlice] is meaningless and ignored.
 *
 * @param align Anchor keyword controlling the translation after uniform scaling.
 * @param meetOrSlice Whether to use the smaller ([MeetOrSlice.MEET]) or
 *   larger ([MeetOrSlice.SLICE]) of the two axis scale factors.
 */
public data class PreserveAspectRatio(
    val align: ParAlignment = ParAlignment.XMID_YMID,
    val meetOrSlice: MeetOrSlice = MeetOrSlice.MEET,
) {
    /** Holds [DEFAULT], the SVG-spec `xMidYMid meet`. */
    public companion object {
        /**
         * The SVG-spec default: `xMidYMid meet` — identical to
         * `PreserveAspectRatio()`, named for expressive call sites.
         */
        public val DEFAULT: PreserveAspectRatio = PreserveAspectRatio()
    }
}

/**
 * Computes the affine transform that maps [viewBox] user-space coordinates into
 * [canvas] pixel coordinates, honouring [par] per SVG spec §7.10.
 *
 * The returned [Affine] satisfies:
 * ```
 * fit = translate(tx, ty) * scale(sx, sy) * translate(-viewBox.x, -viewBox.y)
 * ```
 * where:
 * - When `par.align == NONE`, `(sx, sy) = (canvas.width / viewBox.width,
 *   canvas.height / viewBox.height)` — non-uniform, full stretch.
 * - Otherwise `sx == sy == uniformScale`, with `uniformScale =
 *   min(scaleX, scaleY)` for [MeetOrSlice.MEET] or
 *   `max(scaleX, scaleY)` for [MeetOrSlice.SLICE].
 * - `(tx, ty)` is determined by `par.align`: `XMIN` → 0, `XMID` →
 *   `(canvas.width − viewBox.width * sx) / 2`, `XMAX` →
 *   `canvas.width − viewBox.width * sx` (and symmetrically for Y).
 *
 * Passing this affine to [com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline.toCanvas] maps a viewBox-space [Renderable]
 * tree into canvas space ready for rendering.
 *
 * @param viewBox The `viewBox` declared on the `<svg>` element.
 * @param canvas The target render size in pixels.
 * @param par The `preserveAspectRatio` value controlling scaling and anchoring.
 * @return An [Affine] that transforms viewBox user-space points to canvas pixels.
 */
public fun viewBoxFit(
    viewBox: Rect,
    canvas: Size,
    par: PreserveAspectRatio,
): Affine {
    val scaleX = canvas.width / viewBox.width
    val scaleY = canvas.height / viewBox.height

    val fit =
        when (par.align) {
            ParAlignment.NONE -> {
                // Non-uniform stretch: independent scales, no anchor translation.
                FitComponents(sx = scaleX, sy = scaleY, tx = 0f, ty = 0f)
            }

            ParAlignment.XMIN_YMIN,
            ParAlignment.XMID_YMIN,
            ParAlignment.XMAX_YMIN,
            ParAlignment.XMIN_YMID,
            ParAlignment.XMID_YMID,
            ParAlignment.XMAX_YMID,
            ParAlignment.XMIN_YMAX,
            ParAlignment.XMID_YMAX,
            ParAlignment.XMAX_YMAX,
            -> {
                val uniform =
                    when (par.meetOrSlice) {
                        MeetOrSlice.MEET -> minOf(a = scaleX, b = scaleY)
                        MeetOrSlice.SLICE -> maxOf(a = scaleX, b = scaleY)
                    }
                val axes = par.align.toAxes()
                val xAnchor = axes.first
                val yAnchor = axes.second
                val shiftX =
                    when (xAnchor) {
                        XAnchor.MIN -> 0f
                        XAnchor.MID -> (canvas.width - viewBox.width * uniform) / 2f
                        XAnchor.MAX -> canvas.width - viewBox.width * uniform
                    }
                val shiftY =
                    when (yAnchor) {
                        YAnchor.MIN -> 0f
                        YAnchor.MID -> (canvas.height - viewBox.height * uniform) / 2f
                        YAnchor.MAX -> canvas.height - viewBox.height * uniform
                    }
                FitComponents(sx = uniform, sy = uniform, tx = shiftX, ty = shiftY)
            }
        }

    // fit = translate(tx, ty) * scale(sx, sy) * translate(-viewBox.x, -viewBox.y)
    return Affine.translate(tx = fit.tx, ty = fit.ty) *
        Affine.scale(sx = fit.sx, sy = fit.sy) *
        Affine.translate(tx = -viewBox.x, ty = -viewBox.y)
}

/** Horizontal anchor component of a [ParAlignment] value (excluding [ParAlignment.NONE]). */
private enum class XAnchor { MIN, MID, MAX }

/** Vertical anchor component of a [ParAlignment] value (excluding [ParAlignment.NONE]). */
private enum class YAnchor { MIN, MID, MAX }

/**
 * Decomposes this alignment into its horizontal and vertical anchor components.
 *
 * Precondition: `this != ParAlignment.NONE`. Every call site is inside the
 * nine-value arm of an exhaustive outer `when` that handles [ParAlignment.NONE]
 * in its own branch, so the [ParAlignment.NONE] error arm below is unreachable
 * at those sites. Calling this on [ParAlignment.NONE] throws [IllegalStateException].
 */
private fun ParAlignment.toAxes(): Pair<XAnchor, YAnchor> =
    when (this) {
        ParAlignment.XMIN_YMIN -> XAnchor.MIN to YAnchor.MIN

        ParAlignment.XMID_YMIN -> XAnchor.MID to YAnchor.MIN

        ParAlignment.XMAX_YMIN -> XAnchor.MAX to YAnchor.MIN

        ParAlignment.XMIN_YMID -> XAnchor.MIN to YAnchor.MID

        ParAlignment.XMID_YMID -> XAnchor.MID to YAnchor.MID

        ParAlignment.XMAX_YMID -> XAnchor.MAX to YAnchor.MID

        ParAlignment.XMIN_YMAX -> XAnchor.MIN to YAnchor.MAX

        ParAlignment.XMID_YMAX -> XAnchor.MID to YAnchor.MAX

        ParAlignment.XMAX_YMAX -> XAnchor.MAX to YAnchor.MAX

        ParAlignment.NONE ->
            error(
                message = "NONE has no axis anchors — guard with an outer when before calling toAxes()",
            )
    }

/** Accumulates the four affine inputs computed per [viewBoxFit] branch. */
private data class FitComponents(
    val sx: Float,
    val sy: Float,
    val tx: Float,
    val ty: Float,
)
