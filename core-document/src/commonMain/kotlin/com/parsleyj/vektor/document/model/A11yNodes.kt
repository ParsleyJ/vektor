package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.internal.domain.attribute
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf

/**
 * A `<title>` accessibility node. Parsed and kept in the document
 * tree (reachable via `SvgDocument.walk`) but never rendered —
 * projection emits no `Renderable` for it.
 *
 * Carries the [SvgNode] identity/transform contract for tree
 * uniformity; the transform is always identity and meaningless here.
 *
 * The primary constructor is `internal`; mint via `Build.title(...)`.
 *
 * @property text the title's text content.
 */
@ConsistentCopyVisibility
public data class SvgTitle internal constructor(
    override val nodeId: NodeId,
    val text: String,
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The element's text content. */
        public val Text: Attribute<SvgTitle, String> =
            attribute(
                get = { it.text },
                set = { node, value -> node.copy(text = value) },
            )
    }
}

/**
 * A `<desc>` accessibility node — like [SvgTitle], parse-only.
 *
 * The primary constructor is `internal`; mint via `Build.desc(...)`.
 *
 * @property text the description's text content.
 */
@ConsistentCopyVisibility
public data class SvgDesc internal constructor(
    override val nodeId: NodeId,
    val text: String,
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The element's text content. */
        public val Text: Attribute<SvgDesc, String> =
            attribute(
                get = { it.text },
                set = { node, value -> node.copy(text = value) },
            )
    }
}

/**
 * A `<metadata>` node holding its inner XML verbatim ([rawXml]) —
 * parse-only, never rendered, preserved for future tooling.
 *
 * The primary constructor is `internal`; mint via `Build.metadata(...)`.
 */
@ConsistentCopyVisibility
public data class SvgMetadata internal constructor(
    override val nodeId: NodeId,
    val rawXml: String,
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The verbatim inner XML of the `<metadata>` element. */
        public val RawXml: Attribute<SvgMetadata, String> =
            attribute(
                get = { it.rawXml },
                set = { node, value -> node.copy(rawXml = value) },
            )
    }
}
