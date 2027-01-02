package knotary.app

/**
 * ## 7. Cookbook Extension Card Template
 *
 * When no recipe above fits a new adapter's guarantees, add a sample module under
 * `cookbook/<recipe>/` with a numbered KDoc heading, plant its counterexample in the check
 * that catches it, and run `./gradlew writeCookbook` (`GV-01`) with:
 *
 * - **Pattern name:** `<Name>`
 * - **Direction & Zone:** Inbound (`:in-*`) or Outbound (`:out-*`)
 * - **State category:** Interaction / Authoritative / Derived Cache / Stateless
 * - **Guarantees:** delivery, ordering, concurrency, eviction, or atomicity obligations
 * - **Counterexample:** the planted offence its check must flag
 */

internal const val EXTENSION_CARD_RECIPE: String = "extension-card"
