package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.VektorSlotScope
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.internal.domain.OverlayPlacement
import com.parsleyj.vektor.compose.internal.domain.inverseOrNull
import com.parsleyj.vektor.compose.internal.domain.overlayPlacement
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.SplicedTree
import com.parsleyj.vektor.scene.projection.anyNode
import com.parsleyj.vektor.core.projection.spliceSlots
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.render.SlotPainter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Radian threshold above which a slot frame's skew is reported as a Warning; below it,
 * decompose round-trip noise on translate/scale/rotation frames is ignored.
 */
private const val SLOT_SKEW_EPSILON = 1e-4f

/** How a diagnostic names a placement target. */
private const val ELEMENT_LABEL = "element id"
private const val ANONYMOUS_LABEL = "an element without an id"
private const val SLOT_LABEL = "slot"
private const val DOCUMENT_TOP_LABEL = "the document top"

/** Why a placement names no element. */
private const val UNKNOWN_ID_REASON = "which does not exist"
private const val TEXT_PIECE_REASON = "which is a <tspan> or <a> inside a <text>; slots stand only on elements, such as that <text>"

/** Smallest slot content size in pixels: a box under a pixel wide still lays out one. */
private const val MIN_SLOT_PX = 1

/** Degrees in a half turn, used to convert degrees to radians. */
private const val HALF_TURN_DEGREES: Float = 180f

/**
 * `false` while a `Vektor` with SVG text shows the previous text, which its slots may no longer
 * be made for: the [SlotHost] of that `Vektor` reports nothing until the current text is on
 * screen. It is `true` again for the slots' content.
 */
internal val LocalIsDocumentCurrent: ProvidableCompositionLocal<Boolean> = compositionLocalOf { true }

/**
 * One splice of the declared slots into the canvas tree: what the template draw reads.
 * [fit] is the canvas fit the tree was spliced under; [layers] maps each marker to the
 * recording of its slot's content.
 */
internal class SlotFrame(
    internal val spliced: SplicedTree,
    internal val fit: Affine,
    internal val layers: Map<NodeId, GraphicsLayer>,
) {
    /** Draws a slot's recording at its marker, under the CTM the walk has applied there. */
    internal val painter: SlotPainter =
        SlotPainter { scope, marker ->
            layers[marker.nodeId]?.let { layer -> scope.drawLayer(graphicsLayer = layer) }
        }
}

/**
 * The splice memo of one [SlotHost]. [published] changes only when the canvas tree, the fit
 * or the declared slot set changes, so moving a slot or changing its content never redraws
 * the template.
 */
internal class SlotHostState {
    /** The last splice; written in layout, read by the template draw. `null` before the first layout. */
    internal var published: SlotFrame? by mutableStateOf(value = null)
        private set

    /** The slots declared at the last layout, by key; written in layout, read by the geometry queries. */
    internal var declared: Map<Any, SlotEntry> by mutableStateOf(value = emptyMap())

    /** The hit shapes of the clipped slots; read and written in layout only. */
    internal val hitShapes: SlotHitShapes = SlotHitShapes()

    private var lastTree: List<Renderable>? = null
    private var lastRequest: SpliceRequest? = null
    private var last: SlotFrame? = null

    /**
     * The splice of [request] into [canvasTree]; re-run and re-published only when an input
     * changed.
     */
    internal fun update(
        canvasTree: List<Renderable>,
        fit: Affine,
        request: SpliceRequest,
        layers: Map<NodeId, GraphicsLayer>,
        instrumentation: VektorInstrumentation?,
    ): SlotFrame {
        val current = last
        if (current != null &&
            lastTree === canvasTree &&
            current.fit == fit &&
            lastRequest == request &&
            current.layers == layers
        ) {
            return current
        }
        instrumentation?.countSplice()
        val frame =
            SlotFrame(
                spliced = canvasTree.spliceSlots(slots = request.splices, inputTargets = request.tapTargets, fit = fit),
                fit = fit,
                layers = layers,
            )
        lastTree = canvasTree
        lastRequest = request
        last = frame
        published = frame
        return frame
    }
}

/**
 * Lays out the slots [slots] declares on [slotScope] and the tap boxes [taps] emits over a
 * [canvasTree] fitted by [fit].
 *
 * Measure splices the declared slots into [canvasTree] through [viewState]'s slot state, then
 * measures each slot's box at its on-screen pixel size under the view transform. Placement
 * writes the recording-layer properties that map the content onto its slot box (so the
 * template draw needs no slot geometry) and places the box under the slot's screen transform
 * for input and semantics. The host must be placed before the template's canvas, so the slots
 * record before the template draws.
 *
 * Slot boxes and tap boxes (each a [TapEntry] node of [tapTargets]) share pointer input and are
 * placed at z-indices from their paint order (see [hitZIndex]), so the box painted on top
 * handles a change first and a change it leaves unconsumed reaches the box below. A slot under template clips
 * has the clips' intersection as its hit shape, so a touch in a clipped-away corner falls
 * through.
 *
 * Until [isLoaded], [canvasTree] lacks the pictures still loading, and an image without a size of
 * its own is not in it at all, so [reporter] holds back a missing anchor. Until
 * [LocalIsDocumentCurrent], nothing is reported.
 */
@Composable
internal fun SlotHost(
    viewState: VektorViewState,
    document: SvgDocument,
    canvasTree: List<Renderable>,
    fit: Affine,
    reporter: SlotIssueReporter,
    isLoaded: Boolean,
    tapTargets: Set<NodeId>,
    slotScope: VektorSlotScope,
    taps: @Composable () -> Unit,
    slots: @Composable VektorSlotScope.() -> Unit,
) {
    val state = viewState.slotHost
    val instrumentation = LocalVektorInstrumentation.current
    val isDocumentCurrent = LocalIsDocumentCurrent.current
    DisposableEffect(key1 = state) {
        onDispose { state.declared = emptyMap() }
    }
    Layout(
        content = {
            // A `Vektor` in a slot has a document of its own, made for its own slots.
            CompositionLocalProvider(value = LocalIsDocumentCurrent provides true) {
                slotScope.slots()
            }
            taps()
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val entries = measurables.map { measurable -> measurable.layoutId as? SlotEntry }
        val declared = entries.filterNotNull()
        val anchors = declared.map { entry -> entry.anchor(document = document) }
        val frame =
            state.update(
                canvasTree = canvasTree,
                fit = fit,
                request =
                    SpliceRequest(
                        splices =
                            declared.mapIndexedNotNull {
                                index,
                                entry,
                                ->
                                anchors[index]?.let { entry.splice(declarationIndex = index, anchor = it) }
                            },
                        tapTargets = tapTargets,
                    ),
                layers =
                    declared.associateBy(keySelector = { entry ->
                        entry.markerId
                    }, valueTransform = { entry -> entry.layer }),
                instrumentation = instrumentation,
            )
        state.declared = declared.associateBy { entry -> entry.key }
        state.hitShapes.retain(markers = declared.mapTo(destination = HashSet()) { entry -> entry.markerId })
        val placed =
            measureSlots(
                measurables = measurables,
                entries = entries,
                frame = frame,
                templateToScreen =
                    viewState.viewTransform * fit,
                hitShapes = state.hitShapes,
            )
        val tapBoxes = measureTaps(measurables = measurables, frame = frame)
        if (isDocumentCurrent) {
            val slots =
                MeasuredSlots(
                    declared = declared,
                    anchors = anchors,
                    placedLayers = placed.mapTo(destination = HashSet()) { box -> box.layer },
                )
            reporter.report(slots = slots, frame = frame, document = document, isLoaded = isLoaded)
        }
        layout(width = constraints.minWidth, height = constraints.minHeight) {
            for (slot in placed) {
                slot.layout.applyTo(layer = slot.layer)
                slot.placeable.placeWithLayer(x = 0, y = 0, zIndex = slot.zIndex) { slot.placeOn(scope = this) }
            }
            for (tap in tapBoxes) {
                tap.placeable.place(x = 0, y = 0, zIndex = tap.zIndex)
            }
        }
    }
}

/** The frame the template draws: [state]'s published splice while slots are declared, else none. */
internal fun publishedFrame(
    state: SlotHostState,
    hasSlots: Boolean,
): SlotFrame? =
    if (hasSlots) {
        state.published
    } else {
        null
    }

/**
 * The slots [declared] in one measure: [anchors], parallel to them, has `null` for a placement that
 * names no element, and [placedLayers] are the recordings of those that got a place.
 */
internal class MeasuredSlots(
    internal val declared: List<SlotEntry>,
    internal val anchors: List<SpliceAnchor?>,
    internal val placedLayers: Set<GraphicsLayer>,
)

/**
 * Reports slot problems through [onIssue], each at most once per slot while it stays declared:
 * a placement naming no element or a piece of a text, an anchor missing from the canvas tree, an anchor inside an
 * element another slot replaces, an anchor under a transform without an inverse, a missing
 * geometry on a placement with no default box, a clip that cannot be lifted off an unclipped
 * slot, and a skewed frame (the slot's input and semantics drop the skew). A slot that stops
 * being declared is forgotten, so a problem that returns is reported again. A missing anchor is
 * reported only once the pictures of the document are loaded: it can be an image that is not in
 * the tree until then. Later slots wait behind that anchor so warnings follow declaration order.
 */
internal class SlotIssueReporter(
    private val onIssue: (SvgIssue) -> Unit,
) {
    private val reported: MutableSet<SlotProblem> = LinkedHashSet()

    internal fun report(
        slots: MeasuredSlots,
        frame: SlotFrame,
        document: SvgDocument,
        isLoaded: Boolean,
    ) {
        val declared = slots.declared
        val markers = declared.mapTo(destination = HashSet()) { entry -> entry.markerId }
        reported.retainAll { problem -> problem.markerId in markers }
        for (index in declared.indices) {
            val entry = declared[index]
            val marker = entry.markerId
            val frameCtm = frame.spliced.frames[marker]
            val target = describe(placement = entry.placement)
            if (slots.anchors[index] == null) {
                warnUnknown(entry = entry, document = document)
            } else if (marker in frame.spliced.consumedAnchors) {
                warnConsumed(
                    index = index,
                    slots = slots,
                    replacedId = frame.spliced.consumedAnchors.getValue(key = marker),
                )
            } else if (marker in frame.spliced.missingAnchors) {
                if (!isLoaded) {
                    break
                }
                warn(
                    problem = SlotProblem(markerId = marker, kind = SlotProblemKind.MissingAnchor),
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "slot '${entry.key}' names $target, which is not in the painted tree; it places nothing",
                            source = null,
                        ),
                )
            } else if (frameCtm == null) {
                warnCollapsed(entry = entry, frame = frame, document = document)
            } else if (entry.layer !in slots.placedLayers) {
                warn(
                    problem = SlotProblem(markerId = marker, kind = SlotProblemKind.MissingGeometry),
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "slot '${entry.key}' has no geometry and no default box for $target; it is hidden",
                            source = null,
                        ),
                )
            }
            if (frameCtm != null && marker in frame.spliced.unliftableClips) {
                warn(
                    problem = SlotProblem(markerId = marker, kind = SlotProblemKind.UnliftableClip),
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "slot '${entry.key}' is unclipped, but a filter encloses its clip; the clip stays on the slot",
                            source = null,
                        ),
                )
            }
            val skewX = frameCtm?.let { ctm -> (frame.fit * ctm).decompose().skewX } ?: 0f
            if (abs(x = skewX) > SLOT_SKEW_EPSILON) {
                warn(
                    problem = SlotProblem(markerId = marker, kind = SlotProblemKind.Skew),
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message =
                                "slot '${entry.key}' under a skewed transform: skewX=$skewX rad; " +
                                    "the slot paints with the skew, but its input and semantics are placed without it",
                            source = null,
                        ),
                )
            }
        }
    }

    /**
     * Warns that the placement of [entry] names no element of [document], only a piece of a text
     * or nothing. Runs on every measure, so it does nothing once the problem is reported.
     */
    private fun warnUnknown(
        entry: SlotEntry,
        document: SvgDocument,
    ) {
        val problem = SlotProblem(markerId = entry.markerId, kind = SlotProblemKind.UnknownElement)
        if (problem in reported) {
            return
        }
        val reason =
            if (anchorId(placement = entry.placement)?.let { id -> document.findTspan(id = id) } == null) {
                UNKNOWN_ID_REASON
            } else {
                TEXT_PIECE_REASON
            }
        warn(
            problem = problem,
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "slot '${entry.key}' names ${describe(
                        placement = entry.placement,
                    )}, $reason; it places nothing",
                    source = null,
                ),
        )
    }

    /**
     * Warns that the anchor of the slot at [index] in [slots] is element [replacedId] or inside
     * it, naming the declared slots that replace it. Runs on every measure, so it does
     * nothing once the problem is reported.
     */
    private fun warnConsumed(
        index: Int,
        slots: MeasuredSlots,
        replacedId: NodeId,
    ) {
        val declared = slots.declared
        val anchors = slots.anchors
        val entry = declared[index]
        val problem = SlotProblem(markerId = entry.markerId, kind = SlotProblemKind.ConsumedAnchor)
        if (problem in reported) {
            return
        }
        val replacement = SpliceAnchor.Replace(target = replacedId)
        val replacing = declared.filterIndexed { other, _ -> anchors[other] == replacement }
        val elementId: String =
            checkNotNull(value = replacing.firstNotNullOfOrNull { other -> anchorId(placement = other.placement) }) {
                "consumed anchor without a replacing slot"
            }
        val replacers = replacing.joinToString { other -> "$SLOT_LABEL '${other.key}'" }
        // Only a top-of-group slot can name the replaced element itself.
        if (anchorId(placement = entry.placement) == elementId) {
            warn(
                problem = problem,
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "slot '${entry.key}' names ${describe(
                            placement = entry.placement,
                        )}, which is replaced by $replacers; it places nothing",
                        source = null,
                    ),
            )
        } else {
            warn(
                problem = problem,
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message =
                            "slot '${entry.key}' names ${describe(
                                placement = entry.placement,
                            )}, which is inside $ELEMENT_LABEL '$elementId', " +
                                "replaced by $replacers; it places nothing",
                        source = null,
                    ),
            )
        }
    }

    /**
     * Warns that the slot of [entry] is under a transform without an inverse, naming the outermost
     * element of [document] inside which that is so. Like [warnConsumed], it runs on every measure.
     */
    private fun warnCollapsed(
        entry: SlotEntry,
        frame: SlotFrame,
        document: SvgDocument,
    ) {
        val problem = SlotProblem(markerId = entry.markerId, kind = SlotProblemKind.Collapsed)
        if (problem in reported) {
            return
        }
        val collapsed: List<Renderable> =
            buildList {
                frame.spliced.tree.walk(parentCtm = frame.fit.inverseOrNull() ?: Affine.identity()) { node, ctm ->
                    if (ctm.inverseOrNull() == null) {
                        add(element = node)
                    }
                }
            }
        // The walk meets an element before what is inside it, so the first one is the outermost.
        val outermost =
            collapsed.firstOrNull { node ->
                listOf(element = node).anyNode { inner ->
                    inner.nodeId ==
                        entry.markerId
                }
            }
        val elementId = outermost?.let { node -> document.findById(id = node.nodeId) }?.id
        val element: String = elementId?.let { id -> "$ELEMENT_LABEL '$id'" } ?: ANONYMOUS_LABEL
        warn(
            problem = problem,
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message =
                        "slot '${entry.key}' names ${describe(
                            placement = entry.placement,
                        )}, but inside $element the transform has no inverse; " +
                            "it places nothing",
                    source = null,
                ),
        )
    }

    private fun warn(
        problem: SlotProblem,
        issue: SvgIssue,
    ) {
        if (reported.add(element = problem)) {
            onIssue(issue)
        }
    }
}

/** What is wrong with one slot; one warning per [SlotProblem]. */
private data class SlotProblem(
    val markerId: NodeId,
    val kind: SlotProblemKind,
)

private enum class SlotProblemKind {
    /** The placement names an id that no element of the document has. */
    UnknownElement,

    /** The anchor element is not in the painted tree. */
    MissingAnchor,

    /**
     * The anchor element is inside an element another slot replaces, or is the replaced group
     * of a top-of-group slot, so the replacement's envelope took the anchor.
     */
    ConsumedAnchor,

    /** The anchor element is under a transform without an inverse. */
    Collapsed,

    /** The placement has no default box and the slot gives no geometry. */
    MissingGeometry,

    /** The slot's frame is skewed. */
    Skew,

    /** A filter encloses the clip an unclipped slot should escape. */
    UnliftableClip,
}

/** What [placement] names, for a diagnostic. */
private fun describe(placement: SlotPlacement): String =
    anchorId(placement = placement)?.let { id -> "$ELEMENT_LABEL '$id'" } ?: DOCUMENT_TOP_LABEL

/**
 * A slot's on-screen layout. The content is [widthPx] × [heightPx] pixels; the recording
 * layer maps it onto [geometry]'s box, scaling by ([unitsPerPxX], [unitsPerPxY]) back to user
 * units; [input] places the content's node on screen.
 */
private class SlotLayout(
    val widthPx: Int,
    val heightPx: Int,
    val geometry: SlotGeometry,
    val unitsPerPxX: Float,
    val unitsPerPxY: Float,
    val input: OverlayPlacement,
)

/**
 * A measured slot box with the layer it records into, its layout, the z-index of its paint
 * order (see [hitZIndex]) and its hit shape (`null` for its rectangle).
 */
private class PlacedSlotBox(
    val placeable: Placeable,
    val layer: GraphicsLayer,
    val layout: SlotLayout,
    val zIndex: Float,
    val hitShape: Shape?,
) {
    /** Places the box through [scope] under its screen transform, clipped to its hit shape when it has one. */
    fun placeOn(scope: GraphicsLayerScope) {
        scope.applyPlacement(placement = layout.input)
        if (hitShape != null) {
            scope.shape = hitShape
            scope.clip = true
        }
    }
}

/** The element id [placement] names, or `null` for [SlotPlacement.Top]. */
private fun anchorId(placement: SlotPlacement): String? =
    when (placement) {
        is SlotPlacement.Element -> placement.id
        is SlotPlacement.Below -> placement.id
        is SlotPlacement.Above -> placement.id
        is SlotPlacement.TopOfGroup -> placement.id
        SlotPlacement.Top -> null
    }

/** The splice anchor of [entry] in [document], or `null` when its placement names no element. */
private fun SlotEntry.anchor(document: SvgDocument): SpliceAnchor? {
    val node = anchorId(placement = placement)?.let { id -> document.getElementById(svgId = id) }
    return when (placement) {
        is SlotPlacement.Element -> node?.let { SpliceAnchor.Replace(target = it.nodeId) }
        is SlotPlacement.Below -> node?.let { SpliceAnchor.Below(target = it.nodeId) }
        is SlotPlacement.Above -> node?.let { SpliceAnchor.Above(target = it.nodeId) }
        is SlotPlacement.TopOfGroup -> node?.let { SpliceAnchor.TopOf(group = it.nodeId) }
        SlotPlacement.Top -> SpliceAnchor.Top
    }
}

/** The splice of this slot at [anchor]. */
private fun SlotEntry.splice(
    declarationIndex: Int,
    anchor: SpliceAnchor,
): SlotSplice =
    SlotSplice(
        markerId = markerId,
        anchor = anchor,
        order = order,
        declarationIndex = declarationIndex,
        unclipped = clipping == SlotClipping.None,
    )

/** Measures each spliced slot's box at its on-screen size; unplaced slots are skipped. */
private fun measureSlots(
    measurables: List<Measurable>,
    entries: List<SlotEntry?>,
    frame: SlotFrame,
    templateToScreen: Affine,
    hitShapes: SlotHitShapes,
): List<PlacedSlotBox> {
    val placed = ArrayList<PlacedSlotBox>()
    for (index in measurables.indices) {
        val entry = entries[index]
        val layout =
            entry
                ?.let {
                    slotPose(
                        entry = it,
                        spliced = frame.spliced,
                        templateToScreen = templateToScreen,
                    )
                }?.let { pose ->
                    slotLayout(pose = pose)
                }
        if (entry != null && layout != null) {
            val placeable =
                measurables[index].measure(
                    constraints = Constraints.fixed(width = layout.widthPx, height = layout.heightPx),
                )
            placed +=
                PlacedSlotBox(
                    placeable = placeable,
                    layer = entry.layer,
                    layout = layout,
                    zIndex = hitZIndex(frame = frame, id = entry.markerId),
                    hitShape =
                        hitShapes.shapeFor(
                            entry = entry,
                            spliced = frame.spliced,
                            unitsPerPx = Affine.scale(sx = layout.unitsPerPxX, sy = layout.unitsPerPxY),
                        ),
                )
        }
    }
    return placed
}

/**
 * Where a slot's box lands on screen. [unscaled] is `A = templateToScreen · frame · T(box.xy + c) · R(θ)`
 * with `c` the box centre: the slot's transform to its box centre, without its own scale.
 */
internal class SlotPose(
    internal val geometry: SlotGeometry,
    internal val unscaled: Affine,
) {
    /** Box space (`0..box.width × 0..box.height`, user units) to screen: `A · S(scale) · T(-c)`. */
    internal val boxToScreen: Affine
        get() =
            unscaled *
                Affine.scale(sx = geometry.scaleX, sy = geometry.scaleY) *
                Affine.translate(tx = -geometry.box.width / 2f, ty = -geometry.box.height / 2f)
}

/**
 * The pose of [entry] in [spliced] under [templateToScreen], or `null` when the slot has no
 * frame or no box. Reads the slot's geometry, so callers see its current state.
 */
internal fun slotPose(
    entry: SlotEntry,
    spliced: SplicedTree,
    templateToScreen: Affine,
): SlotPose? {
    val frameCtm = spliced.frames[entry.markerId] ?: return null
    val geometry =
        entry.geometry() ?: spliced.elementBoxes[entry.markerId]?.let { box -> SlotGeometry(box = box) } ?: return null
    val box = geometry.box
    val radians = geometry.rotationDegrees * PI.toFloat() / HALF_TURN_DEGREES
    val unscaled =
        templateToScreen * frameCtm * Affine.translate(tx = box.x + box.width / 2f, ty = box.y + box.height / 2f) *
            Affine.rotate(radians = radians)
    return SlotPose(geometry = geometry, unscaled = unscaled)
}

/**
 * The on-screen layout of a slot at [pose]: the content measures `box.size × (|A·x̂|, |A·ŷ|)`
 * pixels, its on-screen size excluding the slot's own scale.
 */
private fun slotLayout(pose: SlotPose): SlotLayout {
    val box = pose.geometry.box
    val unscaled = pose.unscaled
    val widthPx =
        (
            box.width *
                hypot(
                    x = unscaled.a,
                    y = unscaled.b,
                )
        ).roundToInt().coerceAtLeast(minimumValue = MIN_SLOT_PX)
    val heightPx =
        (
            box.height *
                hypot(
                    x = unscaled.c,
                    y = unscaled.d,
                )
        ).roundToInt().coerceAtLeast(minimumValue = MIN_SLOT_PX)
    val unitsPerPxX = box.width / widthPx
    val unitsPerPxY = box.height / heightPx
    return SlotLayout(
        widthPx = widthPx,
        heightPx = heightPx,
        geometry = pose.geometry,
        unitsPerPxX = unitsPerPxX,
        unitsPerPxY = unitsPerPxY,
        input =
            overlayPlacement(
                bounds = Rect(x = 0f, y = 0f, width = widthPx.toFloat(), height = heightPx.toFloat()),
                ctm = pose.boxToScreen * Affine.scale(sx = unitsPerPxX, sy = unitsPerPxY),
            ),
    )
}

/**
 * Writes the terms that map the recorded content onto its box into [layer]: scale by the
 * slot scale times units per pixel and rotate, both about the content centre, then translate
 * the centre onto the box centre. The marker's CTM supplies every ancestor transform.
 */
private fun SlotLayout.applyTo(layer: GraphicsLayer) {
    val pivotX = widthPx / 2f
    val pivotY = heightPx / 2f
    val box = geometry.box
    layer.pivotOffset = Offset(x = pivotX, y = pivotY)
    layer.scaleX = geometry.scaleX * unitsPerPxX
    layer.scaleY = geometry.scaleY * unitsPerPxY
    layer.rotationZ = geometry.rotationDegrees
    layer.translationX = box.x + box.width / 2f - pivotX
    layer.translationY = box.y + box.height / 2f - pivotY
}
