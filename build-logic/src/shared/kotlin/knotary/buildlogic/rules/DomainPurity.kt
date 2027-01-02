package knotary.buildlogic.rules

/** `.claude/rules/domain-purity.md`. */
internal val domainPurity: RuleFile =
    RuleFile(
        name = "domain-purity",
        title = "Domain & Core Purity Checklist",
        paths =
            listOf(
                "**/domain/**",
                "**/core-*/**",
            ),
        sections =
            listOf(
                element =
                    Section(
                        text =
                            listOf(
                                "When editing any file under `:domain` or `core-*`:",
                                "- Follow **`LP-02`** (stateless `operator fun invoke` use cases live only in `:domain`), **`LP-03`** (strict pure import allowlist — zero platform/UI/I/O/serialization/DI imports), and **`LP-04`** (zero `:out-*` and zero coroutine scheduling/scopes in `core-*`; pure stateless `Flow` combinators and pure `suspend` helpers allowed).",
                                "- Follow **`ST-01`** (no mutable state in `:domain`, except locals and a `private` class that live for one collection of a cold flow; in `core-*` only `internal`/`private` working classes that live for one operation).",
                                "- Follow **`CT-01`** (explicit typed sealed domain errors in return contracts; `require`/`check` for programmer preconditions) and **`CT-05`** (zero ambient clocks, `Random.Default`, or random UUID calls).",
                                "- Follow **`FP-04`** (pack each entry point with its exclusive collaborators in its own subpackage; zero imports between entry points, zero circles; what several share moves to the root package or a declared foundation; only a declared front door knows them all).",
                                "- Follow **`FV-02`** (write Kotest property-based tests for every pure algebraic invariant).",
                            ),
                    ),
            ),
    )
