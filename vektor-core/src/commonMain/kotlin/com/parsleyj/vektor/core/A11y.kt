package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.geometry.Affine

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
data class SvgTitle internal constructor(
    override val nodeId: NodeId,
    val text: String,
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The element's text content. */
        val Text: Attribute<SvgTitle, String> =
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
data class SvgDesc internal constructor(
    override val nodeId: NodeId,
    val text: String,
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The element's text content. */
        val Text: Attribute<SvgDesc, String> =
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
data class SvgMetadata internal constructor(
    override val nodeId: NodeId,
    val rawXml: String,
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The verbatim inner XML of the `<metadata>` element. */
        val RawXml: Attribute<SvgMetadata, String> =
            attribute(
                get = { it.rawXml },
                set = { node, value -> node.copy(rawXml = value) },
            )
    }
}

/**
 * The document's accessible title — the text of the FIRST direct
 * [SvgTitle] child of [SvgDocument.root] (first-wins), or `null` when
 * the root has no direct `<title>`. A `<title>` nested under a `<g>`
 * (or any non-root container) is NOT the document title and is ignored:
 * only `root.children` is scanned, one level deep.
 *
 * Returned verbatim — the parser already trims leading/trailing
 * whitespace at parse time, so no extra trim/collapse is applied here.
 */
val SvgDocument.title: String?
    get() =
        root.children
            .filterIsInstance<SvgTitle>()
            .firstOrNull()
            ?.text

/**
 * The document's accessible description — the text of the FIRST direct
 * [SvgDesc] child of [SvgDocument.root] (first-wins), or `null` when the
 * root has no direct `<desc>`. Like [title], only `root.children` is
 * scanned one level deep; a nested `<desc>` is ignored. Returned
 * verbatim (parser trims at parse time).
 */
val SvgDocument.description: String?
    get() =
        root.children
            .filterIsInstance<SvgDesc>()
            .firstOrNull()
            ?.text

/**
 * The document's metadata — the verbatim inner XML ([SvgMetadata.rawXml])
 * of the FIRST direct [SvgMetadata] child of [SvgDocument.root]
 * (first-wins), or `null` when the root has no direct `<metadata>`. Like
 * [title], only `root.children` is scanned one level deep.
 */
val SvgDocument.metadata: String?
    get() =
        root.children
            .filterIsInstance<SvgMetadata>()
            .firstOrNull()
            ?.rawXml
