package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.Renderable
import kotlin.math.ceil
import kotlin.math.floor

/** Integer device-pixel extent of a backdrop snapshot. */
internal class BackdropPixelBounds(
    internal val left: Int,
    internal val top: Int,
    internal val width: Int,
    internal val height: Int,
)

/** Covers the clamped device bounds with whole pixels. */
internal fun backdropPixelBounds(bounds: Rect): BackdropPixelBounds {
    val left = floor(x = bounds.x).toInt()
    val top = floor(x = bounds.y).toInt()
    return BackdropPixelBounds(
        left = left,
        top = top,
        width = ceil(x = bounds.right).toInt() - left,
        height =
            ceil(x = bounds.bottom).toInt() - top,
    )
}

// Backdrop roots (ADR-0037, Decision 4): the platform seam a reader's
// backdrop snapshot crosses, and the per-draw-pass state the canvas walk
// keeps for it. The walk itself never records: it draws straight onto the
// caller's canvas, so every drawing renders exactly as before. A reader's
// snapshot is produced on demand by RE-DRAWING the nearest root's subtree
// into a fresh platform recording, cut off at the reader, and is cached per
// reader for the pass.

/**
 * An opaque platform handle to a finished backdrop snapshot (ADR-0037, Decision 4). Common code
 * only holds, passes and closes it; each platform actual carries what its renderer binds (the
 * Skiko actual holds the `ImageFilter`, so skikoMain reads `backdrop?.filter` with no cast).
 * The session owns it; renderers must not close it.
 */
internal expect class BackdropBinding {
    /** Releases the platform resources behind the binding. */
    public fun close()
}

/**
 * Everything the platform needs to turn a prefix re-draw into a reader's backdrop binding.
 *
 * @property baseTransform maps the root container's PARENT local space to device pixels; the
 *   platform pre-applies it to the recording canvas so every draw in the re-draw sees the same
 *   device matrix as the live walk (patterns, fragments and text rasterize identically).
 * @property cropTransform maps the root container's own local space to device pixels; [crop] is
 *   expressed in that space and the platform clips the finished picture with it.
 * @property crop the reader's area intersected with the root's `new` region, in the root
 *   container's local space.
 * @property deviceBounds the snapshot's bounds in device pixels: the crop's device bounds
 *   intersected with the drawing surface, and within the effect-layer pixel budget. The
 *   platform sizes its raster from this instead of re-deriving it, so a reader far past the
 *   visible canvas cannot allocate past it.
 * @property pictureToReader maps the recording's space (device pixels) into the reader's layer
 *   space, so `backdrop.eval(p)` samples the same place `content.eval(p)` does.
 */
internal class BackdropRequest(
    internal val baseTransform: Affine,
    internal val cropTransform: Affine,
    internal val crop: Rect,
    internal val deviceBounds: Rect,
    internal val pictureToReader: Affine,
    internal val onIssue: (SvgIssue) -> Unit,
)

/**
 * The platform seam for backdrop snapshots (ADR-0037, Decision 4). Skiko re-draws the prefix
 * into a `PictureRecorder` and rasterizes it at device resolution into an image shader;
 * Android uses a hardware `RenderNode` and rasterizes it into a bitmap shader. The walk calls
 * [recordBackdrop] only for a reader whose program declares a backdrop input and whose
 * nearest root is on the session's stack.
 */
internal interface BackdropRecorder {
    /**
     * Re-draws the root's subtree through [drawPrefix] into a fresh recording, cut to
     * [request.crop], and returns the binding a reader binds as its `backdrop` child, or `null`
     * when the platform cannot produce one. [drawPrefix] receives the recording's [DrawScope].
     */
    public fun recordBackdrop(
        outer: DrawScope,
        request: BackdropRequest,
        drawPrefix: DrawScope.() -> Unit,
    ): BackdropBinding?
}

/** The platform's backdrop recorder for this pass, or `null` when the platform records nothing. */
internal expect fun platformBackdropRecorder(): BackdropRecorder?

/**
 * One backdrop root on the session's stack: the projected container plus the draw-time state
 * the prefix re-draw needs to reproduce the live walk exactly.
 *
 * @property container the root container; the re-draw re-walks its children without
 *   applying the root's clip, mask, opacity, filter or blend.
 * @property documentTransform the session's document transform inside the root, so uniform
 *   scopes in the re-draw report the same document-space bounds as live.
 * @property ambientScale the ambient scale the root's [drawContainer] received.
 * @property baseTransform the canvas matrix at the root's entry (parent local space to device).
 * @property samplingAdjustment the pattern-tile sampling cap in force at the root's entry.
 * @property region the root's `new x y w h` region in the root's local space, or `null`.
 */
internal class BackdropFrame(
    internal val container: Container,
    internal val documentTransform: Affine,
    internal val ambientScale: Float,
    internal val baseTransform: Affine,
    internal val samplingAdjustment: Affine?,
    internal val region: Rect?,
)

/**
 * The backdrop state of one [CanvasDrawSession]: the stack of roots the walk is inside, the
 * per-reader binding cache, and — on a prefix re-draw session — the cutoff that stops the
 * re-draw at the reader.
 *
 * Never global: each draw pass opens its own session. Prefix re-draw sessions share the live
 * session's [cache] (so an earlier reader's binding is reused instead of re-recorded),
 * [platform] and [surface], but own their stack and cutoff.
 *
 * @property platform the platform recorder, or `null` when the platform records nothing.
 * @property cache bindings by reader node id, shared with every prefix re-draw of the pass.
 * @property surface the drawing surface in device pixels — the visible canvas at draw entry.
 *   A snapshot raster never grows past it, which bounds the memory a reader can make the
 *   platform allocate. The default is empty, which intersects every crop to empty: sessions
 *   that never record (pattern tiles, platform `null`) are unaffected.
 */
internal class BackdropSession(
    internal val platform: BackdropRecorder? = null,
    private val cache: MutableMap<NodeId, BackdropBinding> = mutableMapOf(),
    internal val surface: Rect = Rect(x = 0f, y = 0f, width = 0f, height = 0f),
) {
    /** The roots the walk is currently inside, nearest last. */
    private val rootStack: MutableList<BackdropFrame> = mutableListOf()

    /** The reader a prefix re-draw stops at; `null` on a live session. */
    internal var cutoff: Renderable? = null

    /** Whether the re-draw has reached [cutoff]; everything from there on draws nothing. */
    internal var cutoffReached: Boolean = false

    /** Pushes [frame] as the root the walk is entering. */
    internal fun enterRoot(frame: BackdropFrame) {
        rootStack.add(element = frame)
    }

    /** Pops the nearest root, which the walk is leaving. */
    internal fun exitRoot() {
        rootStack.removeAt(index = rootStack.lastIndex)
    }

    /** The nearest root the walk is inside, or `null` when it is inside none. */
    internal fun nearestRoot(): BackdropFrame? = rootStack.lastOrNull()

    /** The cached snapshot binding for the reader [reader], or `null` when none was recorded. */
    internal fun bindingFor(reader: NodeId): BackdropBinding? = cache[reader]

    /** Remembers [binding] as the reader [reader]'s snapshot for the rest of the pass. */
    internal fun rememberBinding(
        reader: NodeId,
        binding: BackdropBinding,
    ) {
        cache[reader] = binding
    }

    /**
     * The prefix re-draw session for a snapshot cut off at [reader]: shares this session's
     * platform, cache and surface, and stops at [reader]. The root stack is copied without its
     * last entry — the roots above the re-drawn root stay visible so the root's own shader step
     * (a reader too) finds its root, and the re-drawn root re-enters its own frame.
     */
    internal fun prefixSession(reader: Renderable): BackdropSession {
        val session = BackdropSession(platform = platform, cache = cache, surface = surface)
        session.rootStack.addAll(elements = rootStack.dropLast(n = 1))
        session.cutoff = reader
        return session
    }

    /** Closes every cached binding. Called once when the live pass ends; prefix sessions never call it. */
    internal fun close() {
        cache.values.forEach { binding -> binding.close() }
        cache.clear()
    }
}

/** The pattern of a `uniform shader backdrop` declaration, as the scan looks for it. */
private const val BACKDROP_DECLARATION_PATTERN: String = "uniform\\s+shader\\s+backdrop\\b"

/** The source text of a `uniform shader backdrop` declaration, as the scan looks for it. */
private val BACKDROP_DECLARATION: Regex = Regex(pattern = BACKDROP_DECLARATION_PATTERN)

/**
 * Whether [program] declares a `uniform shader backdrop` child.
 *
 * ponytail: Skiko's `RuntimeEffect` exposes no declared-children introspection (javap-checked
 * 0.156.1: only `makeShader` / `makeBlender`, and `RuntimeShaderBuilder` only setters), so the
 * declaration is detected by scanning the source. The ceiling: a comment in the program source
 * that mentions `uniform shader backdrop` fools the scan into a false positive (one extra
 * warning, or a bind Skia rejects, which degrades to the input with an issue), and an
 * unusual spelling of a real declaration misses it (transparent backdrop, no warning).
 */
internal fun declaresBackdrop(program: String): Boolean = BACKDROP_DECLARATION.containsMatchIn(input = program)

/** [Affine.inverse], or `null` when the transform flattens the plane (nothing visible under it). */
internal fun Affine.inverseOrNull(): Affine? =
    try {
        inverse()
    } catch (_: ArithmeticException) {
        null
    }
