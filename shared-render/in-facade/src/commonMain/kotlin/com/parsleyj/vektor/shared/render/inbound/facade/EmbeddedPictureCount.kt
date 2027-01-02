package com.parsleyj.vektor.shared.render.inbound.facade

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue

/** A picture that is decoded again counts as one element for this many bytes, about what a short element takes. */
private const val BYTES_PER_ELEMENT: Int = 64

/**
 * The SVG pictures inside one document, at any depth. A file can hold many
 * pictures, and a file that shows another many times multiplies with every
 * level, so they share the [budget] of the document around them: what their
 * references create counts there, and so does a picture that is drawn again.
 *
 * One instance serves one outermost call and is not thread-safe.
 *
 * [onIssue] gets the Errors about the pictures, [onLoadFailure] the warning for
 * each image inside them whose loading threw.
 */
public class EmbeddedPictureCount(
    public val budget: CreationBudget = CreationBudget(),
    private val onIssue: (SvgIssue) -> Unit = {},
    private val onLoadFailure: (SvgIssue) -> Unit = onIssue,
) {
    private val payloads: MutableSet<Int> = mutableSetOf()
    private val errors: MutableSet<String> = mutableSetOf()

    /**
     * Counts the picture written as [bytes] before it is drawn. The first time is free, because the file wrote it;
     * one that does not fit any more throws, so that the warning about the image says why it is missing.
     */
    public fun count(bytes: ByteArray) {
        val fits =
            payloads.add(element = bytes.contentHashCode()) ||
                budget.admits(
                    elements = 1L + bytes.size / BYTES_PER_ELEMENT,
                    parts = 0,
                    issues = IssueSink(function = ::report),
                )
        check(value = fits) { "maxCreatedElements is reached" }
    }

    /** Passes on an Error about a picture, each text once: a part of the picture is missing. */
    public fun report(issue: SvgIssue) {
        if (issue.severity == Severity.Error && errors.add(element = issue.message)) {
            onIssue(
                SvgIssue(
                    severity = Severity.Error,
                    message = "in an embedded SVG picture: ${issue.message}",
                    source = null,
                ),
            )
        }
    }

    /** Passes on the warning about an image inside a picture whose loading threw. */
    public fun reportLoadFailure(issue: SvgIssue) {
        onLoadFailure(issue)
    }
}
