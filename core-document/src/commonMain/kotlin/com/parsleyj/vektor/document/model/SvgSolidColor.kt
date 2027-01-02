package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.paint.Color
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf

/**
 * The SVG Tiny 1.2 `<solidColor>` element: a
 * DEFINITIONAL PAINT-SERVER leaf defining a single solid paint —
 * a colour ([solidColor]) multiplied by an alpha ([solidOpacity]) —
 * referenceable as `fill="url(#id)"` / `stroke="url(#id)"`.
 *
 * Modeled as a leaf-ish [SvgNode] (NOT an [SvgContainer]): it has no
 * children, mirroring the [SvgFilter] precedent. It is also NOT
 * [SvgStylable] — a `<solidColor>` carries no rendered presentation
 * style of its own; its `solid-color`/`solid-opacity` properties are
 * read directly into [solidColor]/[solidOpacity] at parse time, not via
 * the [Style] cascade.
 *
 * Like every paint server (gradients, patterns) it projects to nothing
 * on its own; it is reached only when an element references it through a
 * `url(#id)` paint, where the paint owner
 * ([com.parsleyj.vektor.core.paint.internal.domain.PaintProjection.projectPaint])
 * collapses it to a single `Solid` paint (colour × opacity) — a degenerate
 * gradient.
 *
 * The primary constructor is `internal`; mint via [Build.solidColor].
 */
@ConsistentCopyVisibility
public data class SvgSolidColor internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    /** The `solid-color` paint colour (before [solidOpacity] multiplication). */
    val solidColor: Color,
    /** The `solid-opacity` alpha multiplier (0..1) applied to [solidColor]. */
    val solidOpacity: Float,
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
) : SvgNode
