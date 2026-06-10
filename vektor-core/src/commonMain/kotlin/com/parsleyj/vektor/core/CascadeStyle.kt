package com.parsleyj.vektor.core

/**
 * Pipeline stage 2: resolve the SVG presentation-attribute cascade
 * top-down so every node carries a fully-inherited paint and style
 * by the time it reaches [ProjectGeometry].
 *
 * The default binding is the identity — the current shape coverage
 * has no inheritable paint (each `<circle>` declares its own `fill`).
 * The real cascade arrives once inheritable presentation attributes
 * enter the model.
 */
internal fun interface CascadeStyle {
    operator fun invoke(doc: SvgDocument): SvgDocument
}

/** Pass-through stub used until the real style cascade arrives. */
internal class IdentityCascadeStyle : CascadeStyle {
    override fun invoke(doc: SvgDocument): SvgDocument = doc
}
