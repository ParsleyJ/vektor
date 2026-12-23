package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.render.internal.di.RenderKoin
import com.parsleyj.vektor.render.internal.outbound.PathTranslator
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Deterministic contract pins for the PathTranslator
 * shared-mutable-singleton data race.
 *
 * These pin the *design contract*: path-translation cache state is confined to a single `draw`
 * pass — there is **no** process-wide shared `PathTranslator`/cache, and
 * concurrent draws can never collide because each owns its own cache.
 * They carry no timing window, so they are the reliable red→green signal;
 * the threaded end-to-end repro lives in [PathTranslatorConcurrencyTest].
 *
 * On the `fillType`-clobber hazard (plan §1, the secondary mutation):
 * `drawPath`'s defensive copy of the translated [Path] before setting
 * `fillType` is NOT pinned here, because the property is not observable
 * single-threaded at any seam. Within one draw pass `drawPath`
 * translate-set-`fillType`-and-draws each node atomically: node A is
 * fully painted with its own winding rule before node B is ever
 * processed, so node B clobbering the cache-shared instance afterward
 * cannot affect node A's already-completed paint. The clobber only
 * corrupts output when two THREADS share one translator and interleave
 * set-vs-draw — and that is exactly what [PathTranslatorConcurrencyTest]
 * exercises (on pre-fix `main` that shared-mutation path crashes the JVM
 * in Skia's native `setFillType`). The per-draw confinement asserted
 * below is what removes the cross-render sharing the clobber depended on.
 */
class RendererPerDrawCacheTest {
    /**
     * Pin 1 — no process-wide shared translator/cache.
     *
     * The fix removes the `single { PathTranslator() }` binding so the
     * cache lives only for one `draw` pass (a per-draw local), never a
     * container-owned singleton shared across concurrent renders.
     *
     * Before the fix `renderModule` bound `PathTranslator` as a `single`,
     * so the container resolved a non-null instance. With the binding
     * dropped (plan §5.2) resolution returns `null`.
     */
    @Test
    fun `PathTranslator is not bound as a process-wide single`() {
        val shared = RenderKoin.koin.getOrNull<PathTranslator>()
        assertNull(
            shared,
            "PathTranslator must NOT be a container single — its cache must be " +
                "confined to one draw pass. A process-wide single is " +
                "the shared mutable state that races under concurrent rasterize.",
        )
    }

    /**
     * Pin 2 — distinct translator instances do not share cache state,
     * AND within one instance equal data hits one cached [Path].
     *
     * Two separate [PathTranslator] instances translating structurally
     * equal [PathData] must return DISTINCT [Path] instances: the cache
     * is per-instance, the property per-draw confinement relies on (each draw pass
     * gets its own translator, so concurrent passes cannot collide). The
     * within-instance hit (`assertSame`) is the cache contract the fix
     * deliberately KEEPS — the defensive copy in `drawPath` is what makes
     * that intentional sharing safe.
     *
     * NOTE: this holds on pre-fix `main` already (the cache field was
     * always per-instance), so it is a regression net, not a stub
     * failure. It is kept alongside Pin 1 so the per-instance-confinement
     * contract is asserted directly and explicitly.
     */
    @Test
    fun `distinct PathTranslator instances do not share a process-wide cache`() {
        val data = pathDataAt(7f)
        val a = PathTranslator()
        val b = PathTranslator()
        // Within one instance, equal data hits the same cached instance.
        assertSame(a.translate(data), a.translate(data), "within-instance cache hit")
        // Across instances, equal data must NOT share — no global cache.
        assertNotSame(
            a.translate(data),
            b.translate(data),
            "two PathTranslator instances must not share a process-wide cache",
        )
    }

    private fun pathDataAt(x: Float): PathData =
        PathData(
            persistentListOf(PathCommand.MoveTo(x, 0f), PathCommand.LineTo(x, 1f)),
        )
}
