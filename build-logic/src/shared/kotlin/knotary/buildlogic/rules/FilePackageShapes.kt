package knotary.buildlogic.rules

/** `.claude/rules/05-file-package-shapes.md`. */
internal val filePackageShapes: RuleFile =
    RuleFile(
        name = "05-file-package-shapes",
        title = "File & Package Shapes (`FP-*`)",
        sections =
            listOf(
                element =
                    Section(
                        rules =
                            listOf(
                                Rule(
                                    id = "FP-01",
                                    title = "Canonical Package Formula (1-to-1 with Gradle & Filesystem)",
                                    statement =
                                        listOf(
                                            "Every Kotlin file's `package` must match both its exact directory path under `src/<sourceSet>/kotlin/` and its Gradle module's canonical root package: `<root>.<tier>.<supermodule>.<role>` (`<root>` stands in `gradle.properties`, as `knotary.package=<root>`):",
                                            "  - `core-<name>` → `<root>.core.<name>`",
                                            "  - `lib-<name>` → `<root>.lib.<name>`",
                                            "  - `<tier>-<name>` (root assembly) → `<root>.<tier>.<name>.assembly`",
                                            "  - `<tier>-<name>:domain` → `<root>.<tier>.<name>.domain`",
                                            "  - `<tier>-<name>:in-<role>` → `<root>.<tier>.<name>.inbound.<role>`",
                                            "  - `<tier>-<name>:out-<role>` → `<root>.<tier>.<name>.outbound.<role>`",
                                            "  - `app` / `app-*` → `<root>.app`",
                                            "In library mode a public module (`lib-*` root, `feature-*` root or its `:in-*`, `core-*`) may declare `packageName(…)` in the `knotary { }` block instead (`LB-01`); an internal module behind a lib keeps this formula, and a `samples:<name>` sample is free inside (`LB-05`).",
                                        ),
                                    why =
                                        "A package that mirrors the module and the folder lets anyone find a file from its name.",
                                    check = "Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Set the package to `<root>.<tier>.<supermodule>.<role>` (or `<root>.lib.<name>`, or a declared `packageName(…)` on a library-mode public module) and move the file into the matching folder.",
                                ),
                                Rule(
                                    id = "FP-02",
                                    title = "Bounded Subpackage Depth & No Junk-Drawer Packages",
                                    statement =
                                        listOf(
                                            "At most **2 optional subpackage levels** below a submodule's canonical root package (prefer 1 for simple entry points; use a 2nd level only when a large adapter or domain genuinely needs subdivision).",
                                            "Ban meaningless package segments: `util`, `utils`, `helper`, `helpers`, `common`, `misc`, `base`, `impl`, `other`.",
                                        ),
                                    why = "Deep or meaningless packages hide what the code is about.",
                                    check = "Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Keep at most 2 levels below the module's root package and name each package after what it holds.",
                                ),
                                Rule(
                                    id = "FP-03",
                                    title = "One Primary Concept per File & Filename Matching",
                                    statement =
                                        listOf(
                                            "Every primary domain use case, `*Facade`, `Default*Facade`, `*Handler`, `*Repository`, `*DataSource`, `*Cache`, `*Pool`, `*Gateway`, `*Engine`, `*Codec`, `*Tracker`, and `*Sink` lives in its own file matching its exact class/interface name (`SaveNote.kt`, `NotesFacade.kt`, `DefaultNotesFacade.kt`).",
                                            "Sealed hierarchies (root + subtypes, e.g., `NotesError.kt`) and cohesive top-level component units with private helpers may share one file named after the primary public declaration (within `GL-03`'s 400-line cap).",
                                            "Ban grab-bag filenames: `Utils.kt`, `Helpers.kt`, `Common.kt`, `Misc.kt`, `Extensions.kt`, `Models.kt`, `Types.kt`.",
                                        ),
                                    why = "One concept per file, named after it, makes every file findable by name.",
                                    check = "Konsist.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move each primary concept into its own file named after it, and split grab-bag files by concept.",
                                ),
                                Rule(
                                    id = "FP-04",
                                    title = "Entry-Point Packages & No Circles",
                                    statement =
                                        listOf(
                                            "Applies to **every module**, also one without submodules.",
                                            "A top-level subpackage of a module has one of these roles:",
                                            "  - **Entry point** (the default): one use case, screen, parser or the like, with everything that only it uses, named after it (`.loadnote`, `.archive`, `.gantt`). Entry points **never import each other**.",
                                            """  - **Foundation:** what several entry points share, named in the `knotary { }` block of the root `build.gradle.kts` (`module(":core-draw") { foundation("text", "layout") }`). All packages may import it; it imports no entry point.""",
                                            """  - **Front door:** the one package that knows all entry points and picks the right one, named in the `knotary { }` block of the root `build.gradle.kts` (`module(":core-draw") { frontDoor("diagram") }`). It may import every package of its module except the DI package. No other package of the module may import it, except the DI package. At most one per module.""",
                                            "  - **DI package:** in `:in-*` and `:out-*` modules, the package `di` holds the module's Koin wiring (`LP-06`). It may import every package of its module, and no other package of the module may import it.",
                                            "The **root package** has no role: it may import every package of its module except the front door and the DI package, and every package may import it, as long as the packages form **no circles**.",
                                            "A declaration that ≥2 entry points share moves to the root package or a foundation.",
                                            "When a second entry point needs a declaration named after the first, rename it for what it is and move it to the root package; never copy it.",
                                            "Only production code counts: tests may import across packages.",
                                            "A shared declaration moves back when only one entry point is left, and a module with a single entry point lives in its root package.",
                                        ),
                                    why =
                                        "Entry points that import each other grow into one tangle, and shared code needs one obvious home.",
                                    check =
                                        "Konsist over imports and full names; repo trigger: two sibling entry-point subpackages declaring the same simple type name, cleared by an approved verdict. Left to PR Review: that a declaration named after one entry point is renamed rather than copied when a second needs it, that a shared declaration moves back when only one entry point is left, that a module with a single entry point lives in its root package, and full names inside a string template.",
                                    lane = Lane.Repo,
                                    fix =
                                        "Move what ≥2 entry points share to the root package or a declared foundation, and stop entry points from importing each other.",
                                    trigger = true,
                                ),
                                Rule(
                                    id = "FP-05",
                                    title = "Test Mirroring & Explicit Suffixes",
                                    statement =
                                        listOf(
                                            "Unit tests live in the exact same package as the file under test and use explicit suffixes: `*Test.kt` (unit), `*PropertyTest.kt` (property), `*ContractTest.kt` (multi-adapter outbound contract), `*IntegrationTest.kt` (whole-supermodule), `*ParityTest.kt` (cross-target/evaluator parity), `*ArchitectureTest.kt` (Konsist).",
                                            "Helpers and test data, files without a `@Test`, need none.",
                                        ),
                                    why = "A mirrored test with a clear suffix shows what it tests and how.",
                                    check = "Konsist: the suffix.",
                                    lane = Lane.Module,
                                    fix =
                                        "Put the test in the package of the file it tests and give it the suffix of its kind (`*Test.kt`, `*PropertyTest.kt`, …).",
                                ),
                            ),
                    ),
            ),
    )
