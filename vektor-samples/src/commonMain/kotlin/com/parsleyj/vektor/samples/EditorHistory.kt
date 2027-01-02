package com.parsleyj.vektor.samples

/**
 * Undo and redo over immutable snapshots: [entries] is the timeline and [index] names the entry in
 * effect. A [push] after an undo drops the entries that were ahead of [index].
 */
internal data class EditorHistory<T>(
    val entries: List<T>,
    val index: Int,
) {
    /** The snapshot in effect. */
    val present: T
        get() = entries[index]

    /** Whether [undo] would move to an earlier snapshot. */
    val canUndo: Boolean
        get() = index > 0

    /** Whether [redo] would move to a later snapshot. */
    val canRedo: Boolean
        get() = index < entries.lastIndex

    /** The history with [snapshot] as the new present, discarding anything that could be redone. */
    internal fun push(snapshot: T): EditorHistory<T> =
        EditorHistory(
            entries =
                entries.subList(fromIndex = 0, toIndex = index + 1) + snapshot,
            index = index + 1,
        )

    /** The history one snapshot earlier, or this one when there is nothing to undo. */
    internal fun undo(): EditorHistory<T> =
        if (canUndo) {
            copy(index = index - 1)
        } else {
            this
        }

    /** The history one snapshot later, or this one when there is nothing to redo. */
    internal fun redo(): EditorHistory<T> =
        if (canRedo) {
            copy(index = index + 1)
        } else {
            this
        }
}

/** A history holding only [initial], with nothing to undo or redo. */
internal fun <T> historyOf(initial: T): EditorHistory<T> = EditorHistory(entries = listOf(element = initial), index = 0)
