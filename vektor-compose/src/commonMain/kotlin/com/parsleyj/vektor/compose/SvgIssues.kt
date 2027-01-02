package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.parsleyj.vektor.document.SvgIssue

/**
 * An observable, [androidx.compose.runtime.State]-backed sink for the
 * [SvgIssue]s a render emits, surfacing diagnostics into composition
 * without a hand-built callback sink.
 *
 * Dissolves the stale-callback hazard of the fire-and-forget
 * `onIssue: (SvgIssue) -> Unit` push channel: issues are accumulated in
 * a snapshot-aware list so a composition scope that reads [issues] is
 * automatically subscribed to future appends.
 *
 * **Behaviour**
 *
 * - [report] appends an issue in emission order.
 * - Reading [issues] inside a `@Composable` or snapshot scope subscribes
 *   the reader to subsequent [report] calls, driving recomposition.
 * - [clear] empties the accumulated list (e.g. before re-rendering the
 *   same document).
 *
 * **Usage**
 *
 * Obtain via [rememberSvgIssues]; wire `issues::report` as a render's
 * `onIssue`; observe `issues.issues` in composition:
 *
 * ```kotlin
 * val issues = rememberSvgIssues()
 * Vektor(doc, onIssue = issues::report)
 * LaunchedEffect(issues.issues) { /* log or display */ }
 * ```
 *
 * **Gotcha:** [issues] only drives recomposition when read inside a
 * `@Composable` or snapshot scope. Outside composition the list still
 * accumulates and reads correctly, but without recomposition tracking.
 */
@Stable
public class SvgIssues internal constructor() {
    private val backing: SnapshotStateList<SvgIssue> = mutableStateListOf()

    /**
     * The issues reported so far, in emission order. Reading this inside a
     * `@Composable`/snapshot scope subscribes the reader to later [report]s.
     */
    public val issues: List<SvgIssue> get() = backing

    /** Append [issue] to [issues] in emission order. Pass as `onIssue = issues::report`. */
    internal fun report(issue: SvgIssue) {
        backing += issue
    }

    /** Empty the issue list (e.g. before a re-render). */
    public fun clear() {
        backing.clear()
    }
}

/**
 * Remember a single [SvgIssues] instance across recompositions — the
 * composition-scoped entry point for the observable issue channel.
 *
 * The returned handle is stable for the lifetime of the enclosing
 * composition. Wire it via `onIssue = issues::report` and read
 * `issues.issues` to observe the accumulated diagnostics.
 *
 * @return a recomposition-stable [SvgIssues] handle.
 */
@Composable
public fun rememberSvgIssues(): SvgIssues = remember { SvgIssues() }
