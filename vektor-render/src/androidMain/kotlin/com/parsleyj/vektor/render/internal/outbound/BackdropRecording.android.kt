package com.parsleyj.vektor.render.internal.outbound

// Android records no backdrop yet (ADR-0037, Decision 4): the RenderNode step
// is the next step. A reader keeps today's transparent backdrop and no new
// warning is reported, because the walk only consults the recorder when one
// exists.

internal actual fun platformBackdropRecorder(): BackdropRecorder? = null

/**
 * Android holds no backdrop resources yet (the RenderNode step is the next step): the actual is
 * stateless and no binding is ever created, because [platformBackdropRecorder] returns `null`.
 */
internal actual class BackdropBinding {
    public actual fun close() {
        // Nothing to release: Android creates no bindings until the RenderNode step lands.
    }
}
