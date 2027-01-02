package knotary.buildlogic.rules

/** The pack's name in [knotaryRules], its switch: a project keeps it in its registry to opt in (`IC-01`). */
internal const val IMMUTABLE_COLLECTIONS_PACK: String = "immutable-collections"

/** The package that the pack allows in `:domain`, `core-*` and `:in-facade` (`IC-01`). */
internal const val IMMUTABLE_COLLECTIONS_IMPORT_PREFIX: String = "kotlinx.collections.immutable."

/** `.claude/rules/pack-immutable-collections.md`. */
internal val packImmutableCollections: RuleFile =
    RuleFile(
        name = "pack-immutable-collections",
        title = "Optional Pack: Kotlinx Immutable Collections (`immutable-collections`)",
        paths =
            listOf(
                element = "**/*.kt",
            ),
        sections =
            listOf(
                element =
                    Section(
                        text =
                            listOf(
                                element =
                                    "Enable this pack when using `kotlinx.collections.immutable` for deep " +
                                        "immutability (`BP-02`) in `:domain`, `core-*` and public `:in-facade` " +
                                        "signatures. It is off by default: a project selects it by keeping " +
                                        "`immutable-collections` in `knotaryRules` in `Rulebook.kt`, keeping " +
                                        "`ImmutableCollectionsPackTest.kt`, and adding " +
                                        "`kotlinx-collections-immutable` to the modules that use it.",
                            ),
                        rules =
                            listOf(
                                element =
                                    Rule(
                                        id = "IC-01",
                                        title =
                                            "Kotlinx Immutable Collections at Domain, Core and Facade " +
                                                "Boundaries (`LP-03`, `BP-01` Specialization)",
                                        statement =
                                            listOf(
                                                "With this pack selected, `LP-03` and `LP-04` allow " +
                                                    "`kotlinx.collections.immutable.*` imports in `:domain` and " +
                                                    "`core-*`, and `BP-01` allows these types in public " +
                                                    "`:in-facade` signatures.",
                                                "Without this pack, `kotlinx.collections.immutable.*` stays " +
                                                    "forbidden in `:domain` and `core-*` (`LP-03`, `LP-04`) and " +
                                                    "banned from `:in-facade` (`BP-01`).",
                                                "Use persistent or immutable collection types " +
                                                    "(`ImmutableList`, `ImmutableSet`, `ImmutableMap`, " +
                                                    "`PersistentList`, `PersistentSet`, `PersistentMap`) for " +
                                                    "values that cross a boundary; their contents are deeply " +
                                                    "immutable (`BP-02`, `K-13`).",
                                            ),
                                        why =
                                            "Persistent collections give callers deeply immutable values, and " +
                                                "`BP-02` requires deep immutability at boundaries; keeping the " +
                                                "library opt-in leaves an unrelated project's import allowlist and " +
                                                "dependencies unchanged.",
                                        check =
                                            "Konsist: `LP-03`, `LP-04` and `BP-01` allow " +
                                                "`kotlinx.collections.immutable.*` only when the pack is selected.",
                                        lane = Lane.Module,
                                        fix =
                                            "Select the `immutable-collections` pack in `Rulebook.kt`, keep " +
                                                "`ImmutableCollectionsPackTest.kt`, add " +
                                                "`kotlinx-collections-immutable` to the modules that use it, and " +
                                                "use its immutable types; with the pack off, map them to stdlib or " +
                                                "facade types.",
                                    ),
                            ),
                    ),
            ),
    )
