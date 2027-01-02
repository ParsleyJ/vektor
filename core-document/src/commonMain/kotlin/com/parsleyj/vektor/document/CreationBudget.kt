package com.parsleyj.vektor.document

/**
 * How many parts count as one more element. A part is a point, a character, a
 * gradient stop, a filter primitive or a link between gradients or patterns
 * that is followed: each becomes an object of its own for every copy, so 10,000
 * copies of a polygon of 2,000 points fill a heap of 512 MB. The commands of a
 * path are shared between its copies and are no parts.
 */
private const val PARTS_PER_ELEMENT: Int = 8

/**
 * How many elements the references of a document may create unless a call sets `maxCreatedElements`.
 *
 * `<use>`, markers, patterns, masks, clip paths, `<tref>` and `feImage` copy what they refer to, and copies
 * of copies multiply: a file of one kilobyte can ask for millions of elements. When a document asks for more
 * than the limit, one [Severity.Error] issue says so and what would go over it is not drawn; the rest is.
 *
 * Every element of a copy counts, and so do the groups around it; a marker, pattern, mask, clip path or filter
 * that is used once does not count. The default is enough for a chart of 10,000 points with a marker on each,
 * or for 6,600 letters that are each a `<use>` of a glyph; 4,000 when the glyphs are symbols that clip, which is
 * their default. A dense page exported from a PDF may need a higher value.
 *
 * What a file writes itself does not count: for files from unknown sources, limit the file size as well.
 */
public const val DEFAULT_MAX_CREATED_ELEMENTS: Int = 20_000

/**
 * What references may still create: [maxCreatedElements] elements together. A
 * call that draws a document uses one budget for it and for the SVG pictures
 * inside it, so a file cannot spend the limit again in each of them.
 *
 * Not thread-safe: one instance serves one call.
 */
@InternalVektorApi
public class CreationBudget(
    private val maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
) {
    private var createdElements = 0L
    private var createdParts = 0L

    /** `true` once something did not fit; nothing that costs anything is admitted after it. */
    @InternalVektorApi
    public var isExhausted: Boolean = false
        private set

    /** Whether something was left out, for this limit or for the one on the depth. What was projected then has parts missing. */
    public var hasLeftOut: Boolean = false
        public set

    init {
        require(value = maxCreatedElements >= 0) { "maxCreatedElements must not be negative, was $maxCreatedElements" }
    }

    /**
     * Charge [elements], and [parts] inside them, before they are created;
     * `false` when they do not fit. The first time, one Error goes to [issues].
     */
    public fun admits(
        elements: Long,
        parts: Long,
        issues: IssueSink,
    ): Boolean {
        if (!isExhausted && isExceededBy(elements = elements, parts = parts)) {
            isExhausted = true
            hasLeftOut = true
            issues.report(
                issue =
                    SvgIssue(
                        severity = Severity.Error,
                        message = "references create more than $maxCreatedElements elements (maxCreatedElements); those that would add more are not drawn",
                        source = null,
                    ),
            )
        }
        createdElements += elements
        createdParts += parts
        return !isExhausted
    }

    /** Whether [elements] more, and [parts] more inside them, are over the limit. */
    @InternalVektorApi
    public fun isExceededBy(
        elements: Long,
        parts: Long,
    ): Boolean = createdElements + elements + (createdParts + parts) / PARTS_PER_ELEMENT > maxCreatedElements
}
