package com.parsleyj.vektor.core

/**
 * The parsed, in-memory model of an SVG document — the value type that flows
 * from parser to renderer.
 *
 * This is a placeholder shell. Its real content (root viewBox, child node
 * tree, defs table, style cascade context) is added by the parser/model
 * issues. The shape exists now only so the public [Vektor.rasterize]
 * signature can be locked in early and downstream issues can hold the
 * contract steady while they fill it in.
 *
 * Construction is internal: documents are produced by the parser, not by
 * library consumers. Tests that need a stand-in build one via the no-arg
 * `internal` constructor through their own test fixtures.
 */
class SvgDocument internal constructor()
