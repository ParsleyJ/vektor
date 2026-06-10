package com.parsleyj.vektor.core

/**
 * Lower [this] document into a tree of [Renderable]s by running the
 * four projection-pipeline stages in order:
 * `expandUses → cascadeStyle → projectGeometry → toCanvas`.
 *
 * The return shape is tree-preserving: for a single-root SVG document
 * the list contains exactly one [Container] wrapping the recursively
 * projected children. Future container types (e.g., `<g>`) and slot
 * dispatch can rely on this shape.
 *
 * [isSlot] decides which source nodes graduate into the future
 * `SlotMarker` variant of [Renderable]. Issue 04 does not ship a
 * slot variant — the parameter is forwarded into [ProjectGeometry]
 * but ignored.
 */
fun SvgDocument.renderTree(
    isSlot: (SvgNode) -> Boolean = { false },
): List<Renderable> = renderTree(RenderPipeline.Default, isSlot)

/**
 * Same as [renderTree] but with explicit [bindings]. Internal so
 * per-stage tests can swap stages in isolation while keeping the
 * default-binding public path for production callers.
 */
internal fun SvgDocument.renderTree(
    bindings: RenderPipeline.Bindings,
    isSlot: (SvgNode) -> Boolean,
): List<Renderable> {
    val expanded = bindings.expandUses(this)
    val cascaded = bindings.cascadeStyle(expanded)
    val projected = bindings.projectGeometry(cascaded, isSlot)
    return bindings.toCanvas(projected)
}
