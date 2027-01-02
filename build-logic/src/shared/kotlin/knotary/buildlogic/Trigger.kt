package knotary.buildlogic

/**
 * The JUnit tag of a trigger test: one that looks at the whole repository, so the module lane leaves it out, and the
 * repo lane runs it in each module's task `triggers` (FV-06).
 */
const val TRIGGER: String = "trigger"
