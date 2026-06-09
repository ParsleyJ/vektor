package com.parsleyj.vektor.core

/**
 * The parsed, in-memory model of an SVG document — the value type that flows
 * from parser to renderer.
 *
 * This is a placeholder shell. Its real content (root viewBox, child node
 * tree, defs table, style cascade context) is added by the parser/model
 * issues. The shape exists now only so the public `Vektor.rasterize`
 * signature can be locked in early and downstream issues can hold the
 * contract steady while they fill it in.
 *
 * Direct construction is internal: real documents come from the parser, not
 * from library consumers. Tests that need a stand-in obtain one from
 * [placeholder].
 */
class SvgDocument internal constructor() {
    companion object {
        /**
         * A trivially-empty document used by tests in other modules and by
         * the issue 03 stub rasterizer. Will be retired or repurposed when
         * the real document model lands.
         */
        fun placeholder(): SvgDocument = SvgDocument()
    }
}
