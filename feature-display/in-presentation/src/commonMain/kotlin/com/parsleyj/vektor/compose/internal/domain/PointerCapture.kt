package com.parsleyj.vektor.compose.internal.domain

import com.parsleyj.vektor.document.model.NodeId

/**
 * Pointer capture (ADR-0033): remembers, per pointer id, the node under the pointer at Down, so
 * Move, Up and Cancel of that pointer keep reporting it while the pointer leaves the node. Each pointer
 * has its own entry, so two simultaneous pointers capture independently.
 *
 * Every function returns the node the event should report.
 */
internal class PointerCapture {
    private val capturedNodes = mutableMapOf<Long, NodeId?>()

    /** Captures [hit] for [pointerId] and returns it. */
    internal fun onDown(
        pointerId: Long,
        hit: NodeId?,
    ): NodeId? {
        capturedNodes[pointerId] = hit
        return hit
    }

    /** Returns the node captured for [pointerId], or [hitAtPointer] when that pointer is not down. */
    internal fun onMove(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? = capturedOrHit(pointerId = pointerId, hitAtPointer = hitAtPointer)

    /** Releases the capture for [pointerId] and returns its node, or [hitAtPointer] when it was not down. */
    internal fun onUp(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? = releaseCapture(pointerId = pointerId, hitAtPointer = hitAtPointer)

    /** Releases the capture for [pointerId] and returns its node, or `null` when it was not down. */
    internal fun onCancel(pointerId: Long): NodeId? = releaseCapture(pointerId = pointerId) { null }

    /** Whether [pointerId] went down and has not been released yet. */
    internal fun isCaptured(pointerId: Long): Boolean = capturedNodes.containsKey(key = pointerId)

    /**
     * A move of a pointer that is not pressed is hover. Any capture still held for [pointerId] is stale
     * (its Up was lost), so it is released, and the node under the pointer is reported.
     */
    internal fun onHover(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? {
        capturedNodes.remove(key = pointerId)
        return hitAtPointer()
    }

    /** The captured node of [pointerId] while it is down, leaving the capture in place. */
    private fun capturedOrHit(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? {
        if (isCaptured(pointerId = pointerId)) {
            return capturedNodes[pointerId]
        }
        return hitAtPointer()
    }

    /** Removes the capture of [pointerId] and returns its node, or [hitAtPointer] when it was not down. */
    private fun releaseCapture(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? {
        if (isCaptured(pointerId = pointerId)) {
            return capturedNodes.remove(key = pointerId)
        }
        return hitAtPointer()
    }
}
