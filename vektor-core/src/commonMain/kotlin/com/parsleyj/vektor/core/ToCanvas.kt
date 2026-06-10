package com.parsleyj.vektor.core

/**
 * Pipeline stage 4: fit the projected tree into the on-screen
 * canvas — viewBox math and `preserveAspectRatio` resolution.
 *
 * Issue 04 has no viewBox-fit (the parser stores the viewBox but the
 * renderer assumes a 1:1 mapping). The default binding is the
 * identity. The real implementation lands with issue 17.
 */
internal fun interface ToCanvas {
    operator fun invoke(tree: List<Renderable>): List<Renderable>
}

/** Pass-through stub used until real viewBox-fit arrives. */
internal class IdentityToCanvas : ToCanvas {
    override fun invoke(tree: List<Renderable>): List<Renderable> = tree
}
