package com.parsleyj.vektor.core

/**
 * Hand-rolled bindings for the projection pipeline.
 *
 * Each stage is wired to a default implementation; the public
 * `renderTree` extension reads the four properties and chains them.
 * Stages are swappable for tests by constructing a custom binding
 * via [RenderPipeline.with], which returns a `Bindings` value that
 * `renderTree(bindings = ...)` can consume.
 *
 * A follow-up (issue 04b) replaces this object with a real DI
 * library so consumers and tests can rebind stages declaratively.
 */
internal object RenderPipeline {

    /** The four pipeline stages, in execution order. */
    data class Bindings(
        val expandUses: ExpandUses,
        val cascadeStyle: CascadeStyle,
        val projectGeometry: ProjectGeometry,
        val toCanvas: ToCanvas,
    )

    /** The default bindings — identity stubs everywhere except projection. */
    val Default: Bindings = Bindings(
        expandUses = IdentityExpandUses(),
        cascadeStyle = IdentityCascadeStyle(),
        projectGeometry = CircleAndSvgProjectGeometry(),
        toCanvas = IdentityToCanvas(),
    )

    /**
     * Build a copy of [Default] overriding individual stages. Used by
     * per-stage tests to swap in a recording stub for the stage under
     * test while letting the others default to the identity / real
     * impl.
     */
    fun with(
        expandUses: ExpandUses = Default.expandUses,
        cascadeStyle: CascadeStyle = Default.cascadeStyle,
        projectGeometry: ProjectGeometry = Default.projectGeometry,
        toCanvas: ToCanvas = Default.toCanvas,
    ): Bindings = Bindings(expandUses, cascadeStyle, projectGeometry, toCanvas)
}
