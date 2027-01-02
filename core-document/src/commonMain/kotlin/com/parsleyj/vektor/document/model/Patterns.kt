package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.internal.domain.attribute
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Coordinate system for a `<pattern>`'s tile-box geometry (`patternUnits`).
 *
 * Controls how `x`, `y`, `width`, and `height` on the `<pattern>` element
 * are interpreted. Default is [OBJECT_BOUNDING_BOX]. Distinct from
 * [PatternContentUnits] (which governs the tile's internal coordinate frame)
 * and [GradientUnits] / [ClipPathUnits] (different semantics and different
 * defaults).
 */
public enum class PatternUnits {
    /** `x/y/width/height` are user-space coordinates at the time of reference. */
    USER_SPACE_ON_USE,

    /**
     * `x/y/width/height` are fractions of the painted element's geometry
     * bounding box. Default.
     */
    OBJECT_BOUNDING_BOX,
}

/**
 * Coordinate system for a `<pattern>`'s tile content (`patternContentUnits`).
 *
 * Controls the coordinate frame in which tile child elements are interpreted.
 * Default is [USER_SPACE_ON_USE]. Independent of [PatternUnits]: the tile-box
 * geometry and the tile content can use different coordinate systems
 * simultaneously. Ignored when the pattern has a viewBox.
 */
public enum class PatternContentUnits {
    /** Tile child coordinates are user-space values. Default. */
    USER_SPACE_ON_USE,

    /**
     * Tile child coordinates are fractions of the painted element's geometry
     * bounding box.
     */
    OBJECT_BOUNDING_BOX,
}

/**
 * The `<pattern>` paint server: a definitional tile template referenced via
 * `fill="url(#id)"` / `stroke="url(#id)"` and lowered to
 * [ResolvedPaint.Pattern] at projection time. Never rendered directly.
 *
 * A stylable [SvgNode] leaf — NOT an [SvgContainer] and NOT an [SvgGradient].
 * Its tile template lives in [tile] (not on [SvgContainer.children]), so
 * every exhaustive `when (SvgNode)` site is compiler-checked rather than
 * silently absorbing a pattern into container behavior. The tile children
 * are NOT id-indexed and NOT walked by `doc.walk` / `getElementById`.
 *
 * Geometry attributes are nullable so `href` template inheritance can
 * distinguish authored values from defaults (first-set-wins down the href
 * chain; spec defaults apply only at resolution). A null or zero [width] or
 * [height] produces an empty pattern that renders nothing.
 *
 * The primary constructor is `internal`; mint via [Build.pattern].
 *
 * **Known limitations:** `overflow` is not supported. A reference to an id defined inside a tile, such
 * as a `<clipPath>` or a gradient, finds nothing.
 *
 * @property tile the tile template children (NOT document content — not
 *   in the container-tree index; walked separately by [loadAssets] for
 *   tile `<image>` resolution and by [com.parsleyj.vektor.core.projection.internal.domain.ExpandUses] for tile `<use>` expansion).
 *   If parsing removes all authored child elements, an empty [SvgG] preserves their presence and prevents tile inheritance.
 * @property x tile-box origin x; unset borrows from [href], else `0`.
 * @property y tile-box origin y; unset borrows from [href], else `0`.
 * @property width tile-box width; `null` or `0` → empty pattern → renders nothing.
 * @property height tile-box height; `null` or `0` → empty pattern → renders nothing.
 * @property patternUnits coordinate system for the tile-box geometry (default objectBoundingBox).
 * @property patternContentUnits coordinate system for tile content (default userSpaceOnUse).
 * @property patternTransform extra affine applied to the tiles in the painted shape's user space,
 *   whatever the [patternUnits].
 * @property viewBox content coordinate rectangle; unset borrows from [href].
 * @property preserveAspectRatio viewBox fit policy; unset borrows from [href], then defaults to xMidYMid meet.
 * @property href id of another `<pattern>` to inherit unset attributes and tile from.
 * @property style presentation properties inherited by this pattern's tile.
 */
@ConsistentCopyVisibility
public data class SvgPattern internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val tile: ImmutableList<SvgNode> = persistentListOf(),
    val x: Length? = null,
    val y: Length? = null,
    val width: Length? = null,
    val height: Length? = null,
    val patternUnits: PatternUnits? = null,
    val patternContentUnits: PatternContentUnits? = null,
    val patternTransform: Affine? = null,
    val href: String? = null,
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val style: Style = Style(),
    val viewBox: Rect? = null,
    val preserveAspectRatio: PreserveAspectRatio? = null,
    override val effect: String? = null,
) : SvgStylable {
    /** Typed attribute lenses for rewriting an [SvgPattern] through the document API. */
    public companion object {
        /**
         * Typed attribute lens over [tile].
         *
         * Used by [loadAssets] to write the resolved tile child list back
         * via `setAttrInternal` on the pattern's own (indexed) [nodeId]:
         * tile nodes are not in the container-tree index, so the only way
         * to update them through the normal document-rewrite API is to
         * replace the whole tile list on the pattern node itself.
         */
        @InternalVektorApi
        public val Tile: Attribute<SvgPattern, ImmutableList<SvgNode>> =
            attribute(
                get = { it.tile },
                set = { node, value -> node.copy(tile = value.toPersistentList()) },
            )
    }
}
