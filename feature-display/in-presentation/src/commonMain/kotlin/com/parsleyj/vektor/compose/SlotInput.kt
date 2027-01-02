package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.compose.internal.domain.inverseOrNull
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.feature.display.domain.FramedClip
import com.parsleyj.vektor.feature.display.domain.SlotSplice
import com.parsleyj.vektor.feature.display.domain.SplicedTree
import com.parsleyj.vektor.infra.draw.assembly.toPath

/**
 * Makes a [SlotHost] child share pointer input with its siblings: every child whose bounds
 * contain the pointer receives the event, upper children first, so a change the upper one
 * leaves unconsumed reaches the one below. It handles no events itself.
 */
@InternalVektorApi
public class SharedSlotInputNode :
    Modifier.Node(),
    PointerInputModifierNode {
    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        Unit
    }

    override fun onCancelPointerInput() {
        Unit
    }

    override fun sharePointerInputWithSiblings(): Boolean = true
}

/** The element of [SharedSlotInputNode]. */
private data object SharedSlotInputElement : ModifierNodeElement<SharedSlotInputNode>() {
    override fun create(): SharedSlotInputNode = SharedSlotInputNode()

    override fun update(node: SharedSlotInputNode) {
        Unit
    }
}

/** Shares the pointer input of the [SlotHost] child this modifier is on with its siblings; see [SharedSlotInputNode]. */
@InternalVektorApi
public fun Modifier.sharedSlotInput(): Modifier = then(other = SharedSlotInputElement)

/**
 * The hit shapes of clipped slots, one per marker, rebuilt only when the slot's clip chain or
 * its box in template space changes.
 */
@InternalVektorApi
public class SlotHitShapes {
    private val shapes: MutableMap<NodeId, HitShape> = HashMap()

    /**
     * The hit shape of [entry]'s box in [spliced]: under [SlotClipping.Template], the intersection
     * of the clips still applied to its marker, in the box's pixels, which [unitsPerPx] scales to
     * user units. `null`, the box's rectangle, under [SlotClipping.None], without clips, or when
     * the box is degenerate.
     */
    internal fun shapeFor(
        entry: SlotEntry,
        spliced: SplicedTree,
        unitsPerPx: Affine,
    ): Shape? {
        val chain = spliced.clipChains[entry.markerId].orEmpty()
        val clipped =
            when (entry.clipping) {
                SlotClipping.None -> false
                SlotClipping.Template -> chain.isNotEmpty()
            }
        val templateBox =
            slotPose(entry = entry, spliced = spliced, templateToScreen = Affine.identity())?.let { pose ->
                pose.boxToScreen *
                    unitsPerPx
            }
        if (!clipped || templateBox == null) {
            shapes.remove(key = entry.markerId)
            return null
        }
        val cached = shapes[entry.markerId]
        if (cached != null && cached.chain == chain && cached.templateBox == templateBox) {
            return cached.shape
        }
        val shape =
            templateBox.inverseOrNull()?.let { boxFromTemplate ->
                clipShape(chain = chain, boxFromTemplate = boxFromTemplate)
            }
        shapes[entry.markerId] = HitShape(chain = chain, templateBox = templateBox, shape = shape)
        return shape
    }

    /** Forgets the shapes of markers outside [markers]. */
    internal fun retain(markers: Set<NodeId>) {
        shapes.keys.retainAll(elements = markers)
    }
}

/** The slots and input targets [SlotHost] splices into the canvas tree; see [SlotHostState.update]. */
@InternalVektorApi
public data class SpliceRequest(
    internal val splices: List<SlotSplice>,
    internal val tapTargets: Set<NodeId>,
)

/** A measured tap box with the z-index of its node's paint order; see [hitZIndex]. */
@InternalVektorApi
public class PlacedTapBox(
    internal val placeable: Placeable,
    internal val zIndex: Float,
)

/** Measures each [TapEntry] child at the size it reports, at the z-index of its node's paint order. */
@InternalVektorApi
public fun measureTaps(
    measurables: List<Measurable>,
    frame: SlotFrame,
): List<PlacedTapBox> =
    measurables.mapNotNull { measurable ->
        (measurable.layoutId as? TapEntry)?.let { entry ->
            PlacedTapBox(
                placeable = measurable.measure(constraints = Constraints()),
                zIndex = hitZIndex(frame = frame, id = entry.nodeId),
            )
        }
    }

/**
 * The z-index of [id] among the [SlotHost] children: its paint index in [frame], negated (0 when
 * it is not painted). Compose hit-tests the highest z-index first and, among children that share
 * pointer input, runs the Main pass in reverse hit order, so the child painted on top handles
 * each change first.
 */
@InternalVektorApi
public fun hitZIndex(
    frame: SlotFrame,
    id: NodeId,
): Float = -(frame.spliced.paintIndex[id]?.toFloat() ?: 0f)

/** A built hit shape with the inputs it was built from. */
private class HitShape(
    val chain: List<FramedClip>,
    val templateBox: Affine,
    val shape: Shape?,
)

/** The intersection of [chain]'s clip regions, each mapped by `boxFromTemplate · frame`. */
private fun clipShape(
    chain: List<FramedClip>,
    boxFromTemplate: Affine,
): Shape {
    val region =
        chain
            .map { framed ->
                framed.clip.toPath().apply { transform(matrix = (boxFromTemplate * framed.frame).toComposeMatrix()) }
            }.reduce {
                inner,
                next,
                ->
                Path().apply { op(path1 = inner, path2 = next, operation = PathOperation.Intersect) }
            }
    return GenericShape { _, _ -> addPath(path = region) }
}
