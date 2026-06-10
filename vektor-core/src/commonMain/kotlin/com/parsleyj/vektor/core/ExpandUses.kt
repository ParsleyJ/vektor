package com.parsleyj.vektor.core

/**
 * Pipeline stage 1: rewrite the document so every `<use>` reference
 * is replaced by an inlined copy of its referent. After this stage,
 * the projection logic never has to follow a reference.
 *
 * Issue 04's tracer-bullet slice has no `<use>` elements, so the
 * default binding is the identity. The real implementation lands
 * with issue 12.
 */
internal fun interface ExpandUses {
    operator fun invoke(doc: SvgDocument): SvgDocument
}

/** Pass-through stub used until real `<use>` expansion arrives. */
internal class IdentityExpandUses : ExpandUses {
    override fun invoke(doc: SvgDocument): SvgDocument = doc
}
