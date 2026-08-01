// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for the `animate` overloads below.
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.compose

import com.parsleyj.vektor.build.VektorDsl
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.Attribute
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set

/**
 * Receiver scope of [AnimatedVektor]'s `bindings` block. Each [animate]
 * call declares one attribute binding: a `(target, Attribute)` lens paired
 * with either a directly computed value or a transform over the attribute's
 * current value. Bindings apply in declaration order via a `set(...)` fold;
 * when two bindings hit the same `(target, attribute)`, the later one wins,
 * and a transform declared after another binding on the same attribute
 * reads the already-folded value.
 *
 * The scope instance is retained across recompositions and [reset] before
 * each execution of the block, so the block is re-collected from scratch
 * every time — reading Compose [androidx.compose.runtime.State] inside it
 * is what subscribes [AnimatedVektor] to animation frames.
 */
@VektorDsl
class AnimationBindingScope internal constructor() {
    internal val collected: ArrayList<AttributeBinding<*, *>> = ArrayList()

    internal fun reset() {
        collected.clear()
    }
}

/**
 * Bind the attribute [attr] of the node identified by [id] to the
 * directly computed [value] (typically derived from a Compose-animated
 * `State` read inside the bindings block).
 *
 * If [id] is not present in the document, the binding reports a
 * [Severity.Warning] through [AnimatedVektor]'s `onIssue` and is skipped;
 * same for a node whose type does not match [attr]'s receiver.
 */
context(scope: AnimationBindingScope)
fun <N : SvgNode, V> animate(
    id: NodeId,
    attr: Attribute<N, V>,
    value: V,
) {
    scope.collected += DirectBinding(svgId = null, nodeId = id, attr = attr, value = value)
}

/**
 * Bind the attribute [attr] of the node carrying the SVG `id="..."`
 * attribute [svgId] to the directly computed [value]. Duplicated ids
 * resolve to the first occurrence in document order (same index as
 * [SvgDocument.getElementById]). Missing or type-mismatched targets
 * warn through `onIssue` and are skipped.
 */
context(scope: AnimationBindingScope)
fun <N : SvgNode, V> animate(
    svgId: String,
    attr: Attribute<N, V>,
    value: V,
) {
    scope.collected += DirectBinding(svgId = svgId, nodeId = null, attr = attr, value = value)
}

/**
 * Bind the attribute [attr] of the node identified by [id] to
 * `transform(currentValue)` — e.g. `animate(id, Attributes.Style) {
 * it.copy(strokeDashOffset = offset) }`. The current value is read from
 * the folded document, so a transform sees the effect of bindings declared
 * before it. Missing or type-mismatched targets warn through `onIssue`
 * and are skipped.
 */
context(scope: AnimationBindingScope)
fun <N : SvgNode, V> animate(
    id: NodeId,
    attr: Attribute<N, V>,
    transform: (V) -> V,
) {
    scope.collected += TransformBinding(svgId = null, nodeId = id, attr = attr, transform = transform)
}

/**
 * Bind the attribute [attr] of the node carrying the SVG `id="..."`
 * attribute [svgId] to `transform(currentValue)`. Duplicated ids resolve
 * to the first occurrence in document order. Missing or type-mismatched
 * targets warn through `onIssue` and are skipped.
 */
context(scope: AnimationBindingScope)
fun <N : SvgNode, V> animate(
    svgId: String,
    attr: Attribute<N, V>,
    transform: (V) -> V,
) {
    scope.collected += TransformBinding(svgId = svgId, nodeId = null, attr = attr, transform = transform)
}

/**
 * One declared binding: a target (exactly one of [svgId] / [nodeId] is
 * non-null, enforced by the [animate] constructors) plus the [attr] lens.
 * Subclasses supply the new value; [applyTo] implements the lenient
 * warn-and-skip policy over vektor-build's throwing `set`/`get`.
 */
internal sealed class AttributeBinding<N : SvgNode, V>(
    private val svgId: String?,
    private val nodeId: NodeId?,
    protected val attr: Attribute<N, V>,
) {
    protected abstract fun newValue(
        doc: SvgDocument,
        resolvedId: NodeId,
    ): V

    /**
     * Apply this binding to [doc], returning the edited document — or
     * [doc] unchanged (same instance) with a [Severity.Warning] reported
     * to [onIssue] when the target is missing or its type does not match
     * [attr]'s receiver. Never throws: animation of a document whose node
     * disappeared degrades gracefully instead of crashing every frame.
     */
    fun applyTo(
        doc: SvgDocument,
        onIssue: (SvgIssue) -> Unit,
    ): SvgDocument {
        val node =
            when {
                svgId != null -> doc.getElementById(svgId)
                nodeId != null -> doc.findById(nodeId)
                else -> null
            }
        if (node == null) {
            onIssue(SvgIssue(Severity.Warning, "animate target ${targetLabel()} not found; binding skipped", null))
            return doc
        }
        return try {
            doc.set(node.nodeId, attr, newValue(doc, node.nodeId))
        } catch (e: IllegalArgumentException) {
            onIssue(SvgIssue(Severity.Warning, "animate binding on ${targetLabel()} skipped: ${e.message}", null))
            doc
        } catch (e: ClassCastException) {
            // Erased-generics shape of the same mismatch: the lens's set/get
            // lambda rejects the node after the unchecked `as? N` succeeded.
            onIssue(SvgIssue(Severity.Warning, "animate binding on ${targetLabel()} skipped: ${e.message}", null))
            doc
        }
    }

    private fun targetLabel(): String = if (svgId != null) "svg id '$svgId'" else "node $nodeId"
}

internal class DirectBinding<N : SvgNode, V>(
    svgId: String?,
    nodeId: NodeId?,
    attr: Attribute<N, V>,
    private val value: V,
) : AttributeBinding<N, V>(svgId, nodeId, attr) {
    override fun newValue(
        doc: SvgDocument,
        resolvedId: NodeId,
    ): V = value
}

internal class TransformBinding<N : SvgNode, V>(
    svgId: String?,
    nodeId: NodeId?,
    attr: Attribute<N, V>,
    private val transform: (V) -> V,
) : AttributeBinding<N, V>(svgId, nodeId, attr) {
    override fun newValue(
        doc: SvgDocument,
        resolvedId: NodeId,
    ): V = transform(doc.get(resolvedId, attr))
}

/**
 * Fold every binding over [base] in declaration order — the per-frame
 * derivation [AnimatedVektor] runs each recomposition. Empty bindings
 * (and all-skipped bindings) return [base] itself, preserving the
 * document-identity memo in the downstream [Vektor] call.
 */
internal fun applyBindings(
    base: SvgDocument,
    bindings: List<AttributeBinding<*, *>>,
    onIssue: (SvgIssue) -> Unit,
): SvgDocument {
    var doc = base
    for (binding in bindings) {
        doc = binding.applyTo(doc, onIssue)
    }
    return doc
}
