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
 * Stages resolve from the isolated [CoreKoin] container; tests swap
 * a stage by loading an override module (see [corePipelineModule]).
 *
 * [isSlot] decides which source nodes graduate into the future
 * `SlotMarker` variant of [Renderable]. No slot variant ships today;
 * the parameter is forwarded into [ProjectGeometry] but ignored.
 */
fun SvgDocument.renderTree(
    isSlot: (SvgNode) -> Boolean = { false },
): List<Renderable> {
    val koin = CoreKoin.koin
    val expanded = koin.get<ExpandUses>()(this)
    val cascaded = koin.get<CascadeStyle>()(expanded)
    val projected = koin.get<ProjectGeometry>()(cascaded, isSlot)
    return koin.get<ToCanvas>()(projected)
}
