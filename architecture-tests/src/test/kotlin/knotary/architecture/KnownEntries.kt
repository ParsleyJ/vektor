package knotary.architecture

/**
 * Central exact-count ledger, by rule ID and then by the path that the check names (a file, or a module for FP-04,
 * LB-02 and SM-07): old findings, which only shrink, and verdicts on judgment triggers, which stay as long as what
 * they approve. A rule that isn't here has none, so no old finding is the goal.
 * GV-01 says how entries shrink, move and come in. gate.sh reads them, so each one is written out in full.
 * Detekt's findings have a list of their own: `config/detekt/known.txt`.
 * `approvers` names the people an approval may cite (`GV-01`); adding a name to it is a rule change.
 */
public object KnownEntries {
    public val approvers: Set<String> = setOf(element = "ParsleyJ")

    public val byRule: Map<String, Known> = emptyMap()
}
