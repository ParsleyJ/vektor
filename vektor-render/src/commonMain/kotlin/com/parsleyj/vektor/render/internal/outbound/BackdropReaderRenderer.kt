package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.render.internal.domain.EFFECT_LAYER_MAX_PIXELS
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect

internal class BackdropReaderRenderer(
    private val drawContainer: (DrawScope, Container, CanvasDrawSession, Float) -> Unit,
) {
    /**
     * The backdrop binding for [container] when it is a backdrop reader (ADR-0037,
     * Decision 4), or `null`. A reader is a container whose effect graph carries a
     * shader step whose registered program declares a `uniform shader backdrop`
     * input. With no root on the session's stack the reader keeps today's
     * transparent backdrop and reports ONE warning per draw pass (deduplicated
     * like the other shader issues). With a root, the snapshot is the cached
     * binding for this reader or a fresh prefix re-draw.
     */
    internal fun readerBackdrop(
        scope: DrawScope,
        container: Container,
        session: CanvasDrawSession,
        platform: BackdropRecorder,
    ): BackdropBinding? {
        val graph = container.effect ?: return null
        if (triageEffect(effect = graph) == EffectTriage.Suppressed) {
            return null
        }
        val readers = graph.backdropReaders(effects = session.effects)
        if (readers.isEmpty()) {
            return null
        }
        val backdrops = session.backdrops
        val frame = backdrops.nearestRoot()
        if (frame == null) {
            for (reader in readers) {
                session.reportIssue(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "shader effect '${reader.effectName}' declares a backdrop input but no backdrop root encloses it",
                            source = null,
                        ),
                )
            }
            return null
        }
        val cached = backdrops.bindingFor(reader = container.nodeId)
        if (cached != null) {
            return cached
        }
        val binding =
            recordPrefixBackdrop(
                scope = scope,
                frame = frame,
                reader = container,
                session = session,
                platform = platform,
            )
        if (binding != null) {
            backdrops.rememberBinding(reader = container.nodeId, binding = binding)
        }
        return binding
    }

    /**
     * The backdrop snapshot for [reader] under [frame]'s root: re-draw the root's
     * subtree into a fresh platform recording through a session that stops at
     * [reader], so the picture holds exactly what the root has drawn before the
     * reader. The re-draw skips effects on the root and reader's ancestors,
     * and pre-applies the root's base transform so
     * every draw sees the live device matrix. Earlier readers inside the re-draw
     * reuse their cached bindings, so a later reader sees an earlier reader's
     * output. Returns `null` when the geometry is singular, the crop is empty,
     * the clamped device crop is empty or over the effect-layer pixel budget
     * (one warning), or the re-draw never reached the reader.
     */
    private fun recordPrefixBackdrop(
        scope: DrawScope,
        frame: BackdropFrame,
        reader: Container,
        session: CanvasDrawSession,
        platform: BackdropRecorder,
    ): BackdropBinding? {
        val rootToDevice = frame.baseTransform * frame.container.ctm
        val readerToDevice = session.layerToOuter * scope.drawContext.canvas.deviceMatrix() * reader.ctm
        val rootInverse = rootToDevice.inverseOrNull() ?: return null
        val readerInverse = readerToDevice.inverseOrNull() ?: return null
        val area = (rootInverse * readerToDevice).apply(r = reader.bounds)
        val region = frame.region
        val crop =
            if (region == null) {
                area
            } else {
                area.intersect(other = region) ?: return null
            }
        if (crop.isEmpty) {
            return null
        }
        // Clamp the snapshot to the visible surface: a reader far past it (a
        // zoomed view, a huge element) must not make the platform allocate past
        // it. ponytail: content just outside the surface reads transparent, so
        // a blur at the surface edge fades there; the upgrade path is a margin
        // of the program's reach around the surface.
        val deviceBounds = rootToDevice.apply(r = crop).intersect(other = session.backdrops.surface) ?: return null
        if (deviceBounds.width * deviceBounds.height > EFFECT_LAYER_MAX_PIXELS.toFloat()) {
            session.reportIssue(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "backdrop snapshot too large for the effect-layer pixel budget; it reads transparent",
                        source = null,
                    ),
            )
            return null
        }
        val prefixSession =
            CanvasDrawSession(
                textMeasurer = session.textMeasurer,
                fontResolver = session.fontResolver,
                slotPainter = session.slotPainter,
                samplingAdjustment = frame.samplingAdjustment,
                effects = session.effects,
                onIssue = session::reportIssue,
                documentTransform = frame.documentTransform,
                backdrops = session.backdrops.prefixSession(reader = reader),
                timeSeconds = session.timeSeconds,
            )
        val request =
            BackdropRequest(
                baseTransform = frame.baseTransform,
                cropTransform = rootToDevice,
                crop = crop,
                deviceBounds = deviceBounds,
                pictureToReader = readerInverse,
                onIssue = session::reportIssue,
            )
        val binding =
            platform.recordBackdrop(outer = scope, request = request) {
                drawContainer(this, frame.container, prefixSession, frame.ambientScale)
            }
        if (!prefixSession.backdrops.cutoffReached) {
            // The re-draw never reached the reader: the picture would hold
            // content from after it. Discard rather than hand over a wrong backdrop.
            binding?.close()
            return null
        }
        return binding
    }
}

/** One shader step of a [FilterGraphSpec] whose registered program declares a backdrop input. */
private class BackdropReader(
    val effectName: String,
    val program: String,
)

/**
 * The shader steps of this graph whose programs declare a `uniform shader backdrop`
 * input and resolve in [effects]. Steps with an unknown effect name report their own
 * issue at draw time and read nothing, so they are not readers here.
 */
private fun FilterGraphSpec.backdropReaders(effects: ShaderEffects): List<BackdropReader> =
    nodes.mapNotNull { node ->
        val step = node.op.shaderStepOrNull() ?: return@mapNotNull null
        val program = effects.entries[step.effect]?.program ?: return@mapNotNull null
        if (declaresBackdrop(program = program)) {
            BackdropReader(effectName = step.effect, program = program)
        } else {
            null
        }
    }
