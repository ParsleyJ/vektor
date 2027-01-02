package com.parsleyj.vektor.document

/**
 * How [com.parsleyj.vektor.parse.VektorParser.parse] handles elements outside the supported SVG subset.
 *
 * * [Drop] — the element and its entire subtree are skipped silently
 *   (with an `Info`-severity issue recorded).
 * * [RecurseChildren] — the element itself is dropped, but its
 *   children are processed as if they were direct children of the
 *   element's parent. Useful for unknown wrapper tags that decorate
 *   a known subtree without changing its meaning.
 */
public enum class UnknownPolicy {
    /** Skip the element and its entire subtree silently (records an `Info` issue). */
    Drop,

    /** Drop the element itself but process its children as the parent's. */
    RecurseChildren,
}
