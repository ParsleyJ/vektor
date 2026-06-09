package com.parsleyj.vektor.core

/**
 * The parsed, in-memory model of an SVG document — the value type that flows
 * from parser to renderer.
 *
 * Currently a placeholder shell; its real content (root viewBox, child node
 * tree, defs table, style cascade context) is filled in later. The shape
 * exists now only so the public `Vektor.rasterize` signature can be locked
 * in early.
 *
 * Direct construction is internal: real documents come from the parser, not
 * from library consumers. Tests that need a stand-in obtain one from
 * [placeholder].
 */
class SvgDocument internal constructor() {
    companion object {
        /** A trivially-empty document for use as a test stand-in. */
        fun placeholder(): SvgDocument = SvgDocument()
    }
}
