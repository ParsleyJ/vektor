package com.parsleyj.vektor.core

/**
 * Pipeline stage 2: resolve the SVG presentation-attribute cascade
 * top-down so every node carries a fully-inherited paint and style
 * by the time it reaches [ProjectGeometry].
 *
 * Issue 04 has no inheritable paint (each `<circle>` declares its
 * own `fill`), so the default binding is the identity. The real
 * implementation lands with issue 09.
 */
internal fun interface CascadeStyle {
    operator fun invoke(doc: SvgDocument): SvgDocument
}

/** Pass-through stub used until the real style cascade arrives. */
internal class IdentityCascadeStyle : CascadeStyle {
    override fun invoke(doc: SvgDocument): SvgDocument = doc
}
