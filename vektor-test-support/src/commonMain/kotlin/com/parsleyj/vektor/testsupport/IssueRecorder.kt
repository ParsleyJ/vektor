package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An [IssueSink] that keeps everything reported to it, for the
 * lenient-runtime assertions ("this stage must degrade quietly", "this
 * dangling href must report exactly one Warning").
 *
 * Every module's test set grew its own `val issues = mutableListOf<SvgIssue>()`
 * plus an `onIssue = { issues += it }` lambda, and then asserted on the list
 * by hand. This is that pair with the recurring assertions attached.
 *
 * ```
 * val issues = IssueRecorder()
 * val out = expandUses(doc, issues)
 * issues.assertNone()
 * ```
 *
 * Not thread-safe, and deliberately so: pipeline stages report on the calling
 * thread, and tests drive them from one.
 */
public class IssueRecorder : IssueSink {
    private val collected: MutableList<SvgIssue> = mutableListOf()

    /** Everything reported so far, in report order. */
    public val issues: List<SvgIssue> get() = collected.toList()

    override fun report(issue: SvgIssue) {
        collected += issue
    }

    /**
     * Assert that nothing was reported — the "clean run" contract.
     *
     * @param message optional prefix explaining what should have been clean.
     */
    public fun assertNone(message: String? = null) {
        assertTrue(
            actual = collected.isEmpty(),
            message = (message?.let { "$it: " } ?: "") + "expected no issues, got $collected",
        )
    }

    /**
     * Assert exactly [count] issues were reported.
     *
     * @param count the expected number of reports.
     * @param message optional prefix explaining what was being exercised.
     */
    public fun assertCount(
        count: Int,
        message: String? = null,
    ): Unit =
        assertEquals(
            expected = count,
            actual = collected.size,
            message = (message?.let { "$it: " } ?: "") + "wrong issue count; got $collected",
        )

    /**
     * Assert at least one reported issue matches both filters.
     *
     * @param severity required severity, or `null` to accept any.
     * @param messageContains substring the issue message must contain, or
     *   `null` to accept any message.
     */
    public fun assertAny(
        severity: Severity? = null,
        messageContains: String? = null,
    ): Unit =
        assertTrue(
            actual =
                collected.any { issue ->
                    (severity == null || issue.severity == severity) &&
                        (messageContains == null || messageContains in issue.message)
                },
            message = "no issue matched severity=$severity, messageContains=$messageContains; got $collected",
        )
}
