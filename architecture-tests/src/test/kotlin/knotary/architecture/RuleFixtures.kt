package knotary.architecture

/**
 * Prefix of rule IDs that tests invent. It is longer than the four letters `RulebookIntegrityTest` reads as a
 * citation, so no fixture ID can cite a real rule.
 */
internal const val FIXTURE_RULE_PREFIX: String = "FIXTURE"

/** An ID of a test fixture rule: [number] after [FIXTURE_RULE_PREFIX], uncitable by design. */
internal fun fixtureId(number: String): String = "$FIXTURE_RULE_PREFIX-$number"
