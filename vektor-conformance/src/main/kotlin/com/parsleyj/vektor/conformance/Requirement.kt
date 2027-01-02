package com.parsleyj.vektor.conformance

// Catalog tokens of the `status` field; `Status.fromToken` maps them to the sealed hierarchy.
private const val TOKEN_IMPLEMENTED: String = "implemented"
private const val TOKEN_PARTIAL: String = "partial"
private const val TOKEN_NOT_IMPLEMENTED: String = "not-implemented"
private const val TOKEN_OUT_OF_SCOPE: String = "out-of-scope"
private const val TOKEN_NOT_TESTABLE: String = "not-testable"

/**
 * Normative force of a requirement.
 *
 * The RFC-2119 keywords carry their usual meaning. [ERROR] is added for the many
 * SVG 1.1 constraints phrased as "… is an error" / "the element is in error"
 * rather than with a modal verb — in a finalized W3C Recommendation these are
 * normative through the error-processing rules (Appendix F), so the catalog
 * records them as first-class requirements.
 */
public enum class Level {
    MUST,
    MUST_NOT,
    REQUIRED,
    SHALL,
    SHALL_NOT,
    SHOULD,
    SHOULD_NOT,
    RECOMMENDED,
    MAY,
    OPTIONAL,
    ERROR,
    ;

    public companion object {
        /** Parses a catalog `level` token (case-insensitive, `-`/`_` interchangeable). */
        public fun fromToken(token: String): Level {
            val normalized =
                token
                    .trim()
                    .uppercase()
                    .replace(oldChar = '-', newChar = '_')
                    .replace(oldChar = ' ', newChar = '_')
            return entries.firstOrNull { it.name == normalized }
                ?: throw IllegalArgumentException(
                    "unknown level \"$token\"; expected one of ${entries.joinToString { it.name }}",
                )
        }
    }
}

/**
 * Implementation/coverage status of a requirement, modelled as a sealed hierarchy
 * so the coverage obligation lives at the type level — mirroring how the resvg
 * suite's `EntryPolicy.WithThreshold` makes only the threshold-bearing arms
 * carry a floor while `Skip` is excluded.
 *
 * * [Enforced] — the requirement is claimed implemented, so it MUST have a
 *   covering test (else the checker fails).
 * * [Backlog] — known to lack full coverage; acquiring a test is a signal to
 *   graduate the status (the checker's graduation-bite), not a silent pass.
 * * [Excluded] — no coverage obligation, but the exclusion must be justified in
 *   `notes`.
 */
public sealed interface Status {
    /** Carries a coverage obligation: at least one test must cover the requirement. */
    public sealed interface Enforced : Status

    /** Not (fully) implemented yet: expected to lack coverage. */
    public sealed interface Backlog : Status

    /** Out of the tested surface: no obligation, but `notes` must justify it. */
    public sealed interface Excluded : Status

    /** Implemented and expected to be covered by ≥1 test. */
    public data object Implemented : Enforced

    /** Partially implemented, or implemented with a documented spec divergence. */
    public data object Partial : Backlog

    /** Recognized but not yet implemented. */
    public data object NotImplemented : Backlog

    /** Deliberately out of scope (e.g. a feature VeKTor does not support). */
    public data object OutOfScope : Excluded

    /** Normative but not mechanically testable in this project. */
    public data object NotTestable : Excluded

    public companion object {
        /** Parses a catalog `status` token into its [Status]. */
        public fun fromToken(token: String): Status =
            when (token.trim()) {
                TOKEN_IMPLEMENTED -> {
                    Implemented
                }

                TOKEN_PARTIAL -> {
                    Partial
                }

                TOKEN_NOT_IMPLEMENTED -> {
                    NotImplemented
                }

                TOKEN_OUT_OF_SCOPE -> {
                    OutOfScope
                }

                TOKEN_NOT_TESTABLE -> {
                    NotTestable
                }

                else -> {
                    throw IllegalArgumentException(
                        "unknown status \"$token\"; expected one of implemented, partial, " +
                            "not-implemented, out-of-scope, not-testable",
                    )
                }
            }
    }
}

/**
 * Stable, human-readable identifier of a requirement, e.g. `SVG11.9.2.09`
 * (spec, section, ordinal). Section numbers are frozen in a finalized W3C
 * Recommendation, so the id survives re-ingestion of the spec.
 */
@JvmInline
public value class RequirementId(
    val value: String,
) {
    override fun toString(): String = value
}

/**
 * One normative statement extracted from the SVG 1.1 (Second Edition)
 * Recommendation, plus its project-side triage.
 *
 * @property section spec section number (e.g. `9.2`).
 * @property anchor HTML fragment id of the section, for deep-linking; null if unknown.
 * @property text verbatim normative sentence (see `W3C-LICENSE-NOTICE.md`).
 * @property textSha short hash of [text] for drift detection on re-ingest; null when
 *   hand-authored and not yet stamped by the ingester.
 * @property notes required when [status] is [Status.Excluded]; free-form otherwise.
 * @property adr optional ADR number cross-linking the design decision.
 */
public data class Requirement(
    val id: RequirementId,
    val chapter: Int,
    val section: String,
    val anchor: String?,
    val level: Level,
    val text: String,
    val textSha: String?,
    val status: Status,
    val notes: String,
    val adr: String?,
)
