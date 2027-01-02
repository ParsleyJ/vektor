package knotary.buildlogic.rules

/** `.claude/rules/kotlin-style.md`. */
internal val kotlinStyle: RuleFile =
    RuleFile(
        name = "kotlin-style",
        title = "Kotlin Readability, Structure & Global Guardrails (`K-07..14`, `K-18`, `GL-*`)",
        paths =
            listOf(
                element = "**/*.kt",
            ),
        sections =
            listOf(
                Section(
                    heading = "Talkative Readability & Structure (`K-07..14`, `K-18`)",
                    rules =
                        listOf(
                            Rule(
                                id = "K-07",
                                title = "No Magic Literals",
                                statement =
                                    listOf(
                                        "Name domain, threshold, timing, and protocol literals with constants, enums, or sealed types. Free: `-1`, `0`, `1`, `2`, `0.5`, `100`, `180`, `360`, the empty string, test fixtures, and committed generated data (`GV-03`).",
                                        "A timing, a threshold or a protocol value gets a name even when it is one of the free numbers.",
                                        "A local variable's name counts as the number's name: `val columns = 3`, but not for a number in a lambda of its value: `val fees = items.map { it.price * 37 }`.",
                                        "A constant whose whole name is a number word only repeats the number: `ZERO`…`TWELVE`, `HUNDRED`, `THOUSAND`, `HALF`, `THIRD`, `QUARTER`, `THREE_QUARTERS`, `DOUBLE`, `TWICE`, also with `_F`. Name what the number means, or write it if it is free.",
                                        "In a call, the parameter's name counts as the number's name: `Pen(width = 4)`.",
                                        "So does a property's name for the numbers in its value: a named table such as `val LETTER_HEIGHTS = listOf(0.71, 0.74)` names them, and a list of numbers inside a function moves into such a table.",
                                        "A number in a getter, a lambda, a function or an `init` block of that value is code, not a table, and needs a name of its own: `get() = rows * ROW_HEIGHT`.",
                                        "A number that is all that a getter gives, or all that the property's own lambda gives (`val week = { 7 }`, `by lazy { 7 }`, not `List(size = 8) { 7 }`), is named by the property's name.",
                                    ),
                                why = "A named number says what it means and changes in one place.",
                                check =
                                    "Detekt `MagicNumber`, which passes such a number, and Knotary's own rule `MagicNumberInProperty`, which finds one in a getter, a lambda, a function or an `init` block and reads the free numbers from `MagicNumber`'s `ignoreNumbers`. Konsist finds a constant named with a number word. Left to a reviewer: timings, thresholds and protocol values among the free numbers or in local variables, limits and waiting times in calls, a number before `::` (`37::plus`), whether a property's name says what its numbers are, and what both rules let go in any function: a default value, a number that is all that a function or a `return` gives, the receiver of an extension call (`4.scaled()`), a lambda in a named argument (`map(transform = { it * 37 })`) and `hashCode()`.",
                                lane = Lane.Module,
                                fix =
                                    "Name the literal: a constant, an enum, a named argument, a local variable or a named table. Rename a constant called after its number for what the number means.",
                            ),
                            Rule(
                                id = "K-08",
                                title = "Property Access Over Positional Destructuring",
                                statement =
                                    listOf(
                                        element =
                                            "No destructuring declarations in `:domain`: neither `val (a) = …` or `val (a, b) = …`, nor `for ((a, b) in …)`, nor a lambda parameter list `{ (a) -> …}` or `{ (a, b) -> …}` — except a `for` loop or a lambda whose destructured value is a `Map.Entry`, such as `for ((k, v) in map)` over a `Map` or `map.forEach { (k, v) -> … }`.",
                                    ),
                                why = "Positional destructuring silently changes meaning when fields are reordered.",
                                check = "Detekt with Knotary's own rule `DomainDestructuring`.",
                                lane = Lane.Module,
                                fix =
                                    "In `:domain`, read properties by name instead of positional destructuring; a `for` loop or a lambda whose destructured value is a `Map.Entry` may destructure.",
                            ),
                            Rule(
                                id = "K-09",
                                title = "Positive Booleans & Direct Guards",
                                statement =
                                    listOf(
                                        "Name Booleans positively; avoid double negatives, inverted guards, `takeIf`, and `takeUnless`.",
                                        "An early return that keeps a function simple and its indentation low is fine, however many a function has: Detekt's `ReturnCount` is off.",
                                    ),
                                why = "Positive names and plain guards read without a mental negation.",
                                check = "Detekt `ForbiddenMethodCall` + PR Review.",
                                lane = Lane.Module,
                                fix = "Name the Boolean positively, and replace `takeIf`/`takeUnless` with an `if`.",
                            ),
                            Rule(
                                id = "K-10",
                                title = "Mandatory Braces & Multi-Line Bodies",
                                statement =
                                    listOf(
                                        element =
                                            "Every `if`, `else`, `for`, `while`, and `do` has braces with the body on its own line.",
                                    ),
                                why = "Braces and a body on its own line keep control flow visible and diffs safe.",
                                check = "Detekt with Knotary's own rule `MandatoryBraces` + ktlint.",
                                lane = Lane.Module,
                                fix = "Run `./gradlew :<m>:fix`: it puts in the braces and the line breaks.",
                            ),
                            Rule(
                                id = "K-11",
                                title = "No Custom Domain Operators or Infix Functions",
                                statement =
                                    listOf(
                                        element =
                                            "Avoid custom `operator` and `infix` declarations in domain code except standard equality/comparison and `operator fun invoke` on `:domain` use cases (stateless: `ST-01`) (`LP-02`).",
                                    ),
                                why = "Custom operators hide what domain code does behind symbols.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "In domain code, replace a custom `operator` or `infix` function with a named function, except equality and comparison and `invoke` on a `:domain` use case.",
                            ),
                            Rule(
                                id = "K-12",
                                title = "Class Member Ordering",
                                statement =
                                    listOf(
                                        element =
                                            "Order members strictly as: properties & `init` → secondary constructors → public/internal methods → private helpers → `companion object`.",
                                    ),
                                why = "A fixed member order lets readers find things in any class.",
                                check = "Detekt `ClassOrdering`.",
                                lane = Lane.Module,
                                fix =
                                    "Reorder: properties and `init`, secondary constructors, public/internal methods, private helpers, `companion object`.",
                            ),
                            Rule(
                                id = "K-13",
                                title = "Companion Object Discipline",
                                statement =
                                    listOf(
                                        "A `companion object` holds only immutable values — a `const val` or a `val` of a provably immutable type — and functions named `from*`, `parse*`, `of*` or `create*`, where the prefix ends the name or is followed by a capital (`fromJson`, `of`; not `offset`, `offer`, `parser`): no `var`, no other function, no nested declaration, no `init` block.",
                                        "Provably immutable means: a primitive, `String`, a `kotlin.time.Duration`, `Regex`, a read-only `List`/`Set`/`Map` of such types, a kotlinx immutable collection, an enum, or a project class or object whose properties are all `val` of such types, resolved in the scanned files; an unwritten type counts when its initializer shows one of these.",
                                        "Any other type, third-party included, fails unless `KnownEntries.kt` has a `K-13` entry for that file whose reason starts `approved by <name> <yyyy-mm-dd>` (`GV-01`).",
                                        "Two exemptions: a `@JvmStatic` function annotated `@BeforeAll` or `@AfterAll` in a test source set, and an `override` member of a companion that implements an interface or class (`KSerializer`, `Parcelable.Creator`).",
                                    ),
                                why = "A companion object full of logic is a hidden global.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Keep only immutable values and `from*`/`parse*`/`of*`/`create*` factories in the companion, and move the rest out; a `val` of any other type needs a person's approval in `KnownEntries.kt`; a test companion keeps its `@JvmStatic` `@BeforeAll`/`@AfterAll` hooks, and an implementing companion keeps its `override` members.",
                            ),
                            Rule(
                                id = "K-14",
                                title = "Zero Runtime Reflection",
                                statement =
                                    listOf(
                                        element =
                                            "Ban `kotlin.reflect.*` and `java.lang.reflect.*` in production code (and never compare classes or rely on `::class.simpleName`/`javaClass` where shrinkers merge/rename classes).",
                                    ),
                                why = "Reflection breaks under shrinkers and hides calls from the compiler.",
                                check = "Detekt `ForbiddenImport`.",
                                lane = Lane.Module,
                                fix = "Replace reflection with an explicit `when`, a map, or a sealed type.",
                            ),
                            Rule(
                                id = "K-18",
                                title = "Size & Complexity Limits",
                                statement =
                                    listOf(
                                        "Functions, classes, files, conditions, nesting and parameter lists stay within the limits of Detekt's `complexity` rule set: Detekt's defaults, under what `config/detekt/detekt.yml` changes.",
                                        "`./gradlew :<module>:detektRules` writes every active Detekt rule, its rule ID and its limits to `build/generated/knotary/detekt-rules.txt`, and every Detekt finding names its rule ID and limits.",
                                        "Every active Detekt rule set serves one rule ID, and a rule that a narrower rule names serves that one.",
                                    ),
                                why =
                                    "A limit that the build states and checks ends the argument about how long is too long, and a finding that names its rule says where to read why.",
                                check =
                                    "Detekt's `complexity` rule set; the `detektRules` task fails on an active rule whose set has no rule ID.",
                                lane = Lane.Module,
                                fix =
                                    "Split the function, class or condition until it is within the limit that the finding names; a parameter with a default value doesn't count. A new rule set gets its rule ID in build-logic's `DetektRuleIds`.",
                            ),
                        ),
                ),
                Section(
                    heading = "Global Standing Rules (`GL-*`)",
                    rules =
                        listOf(
                            Rule(
                                id = "GL-01",
                                title = "Exhaustive `when` Over Sealed Types (No `else`)",
                                statement =
                                    listOf(
                                        "Never narrow a sealed hierarchy with `if (x is Sub)` or `as? Sub`, and never add an `else` branch to a `when` over a sealed type.",
                                        "Name every subtype explicitly (using `is Foo -> Unit` for intentional no-ops and `error(...)` for impossible cases) so adding a subtype fails every branch site at compile time.",
                                        "A sealed type with a subtype that can't be named from there (private, or internal in a library) needs its `else` and keeps it.",
                                        "Naming every subtype costs nothing in Detekt's `CyclomaticComplexMethod`: a branch that is one expression without braces doesn't count (`ignoreSimpleWhenEntries`).",
                                    ),
                                why =
                                    "Naming every subtype makes a new subtype break every branch site at compile time.",
                                check =
                                    "the Kotlin compiler + Knotary's own Detekt rule `SealedWhenElse`, which finds the `else`. Left to a reviewer: `if (x is Sub)`, `as? Sub`, a `when` without a subject or over a type parameter, and source sets that only iOS or web compiles.",
                                lane = Lane.Module,
                                fix =
                                    "Replace the `is` check, the `as?` or the `else` with an exhaustive `when` that names every subtype (`is Foo -> Unit` for a no-op, `error(...)` for an impossible case); keep the `else` only where a subtype can't be named from there.",
                            ),
                            Rule(
                                id = "GL-02",
                                title = "Zero Local Functions",
                                statement =
                                    listOf(
                                        "Never declare a `fun` inside another `fun`.",
                                        "Hoist helpers to file-private functions or `private` members with explicit parameters (override methods inside anonymous `object : Foo()` are permitted).",
                                    ),
                                why = "Local functions hide data flow in closures and can't be tested or reused.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix =
                                    "Hoist the local function to a file-level `private fun` or a `private` member with explicit parameters.",
                            ),
                            Rule(
                                id = "GL-03",
                                title = "File Size, Explicit Imports & Zero Warnings",
                                statement =
                                    listOf(
                                        "Max **400 lines per production file** and **600 per file of a test source set**; `build/generated/**` and a committed generated file in a `generated/` folder whose first line is its `GV-03` header are exempt.",
                                        "Max 120 characters per line; a line that holds only a string, a comment with a link, an entry in `KnownEntries.kt`, or generated data (`GV-03`) may be longer.",
                                        "Zero wildcard imports.",
                                        "Strict ktlint formatting and `allWarningsAsErrors = true`.",
                                        "Zero findings from the Detekt rules that no narrower rule names: those of the `comments`, `empty-blocks`, `naming`, `performance`, `potential-bugs`, `standard-library` and `style` sets, and of Knotary's own `knotary` set; `detektRules` lists each with its rule ID (`K-18`).",
                                    ),
                                why =
                                    "Small files, explicit imports and zero warnings keep code readable and every finding visible.",
                                check = "Konsist + Detekt + ktlint + Kotlin compiler.",
                                lane = Lane.Module,
                                fix =
                                    "Split a production file over 400 lines or a test file over 600 (not a generated one), wrap a line over 120 characters unless it holds only a string, a comment with a link, an entry in `KnownEntries.kt` or generated data, replace wildcard imports, format with ktlint and fix every warning.",
                            ),
                            Rule(
                                id = "GL-04",
                                title = "Zero Real-Time Waits in Tests",
                                statement =
                                    listOf(
                                        element =
                                            "Never call `Thread.sleep` or real-dispatcher `delay(...)` in tests; use `kotlinx-coroutines-test` virtual time and injected clocks.",
                                    ),
                                why = "Real waits make tests slow and flaky.",
                                check = "Konsist.",
                                lane = Lane.Module,
                                fix = "Use `kotlinx-coroutines-test` virtual time and an injected clock.",
                            ),
                            Rule(
                                id = "GL-05",
                                title = "No `@Suppress`",
                                statement =
                                    listOf(
                                        "Never silence a finding in the code: no `@Suppress`, `@file:Suppress`, `@SuppressWarnings` or `@SuppressLint`, in production code, test code or `*.kts` files, whether Detekt, ktlint, Android Lint or the compiler found it.",
                                        "A finding that can't go yet is counted with its reason in `config/detekt/known.txt` or `KnownEntries.kt` (`GV-01`).",
                                        "Findings of ktlint, Android Lint and the compiler have no list, so there the `@Suppress` itself is counted, under `GL-05`.",
                                    ),
                                why = "A silenced finding is debt that nobody counts.",
                                check =
                                    "Konsist, which reads `*.kts` files as text. Left to a reviewer: options in a build file that switch a finding off, and a `@Suppress` inside a string template.",
                                lane = Lane.Module,
                                fix =
                                    "Fix the finding; if it can't go yet, ask a person to count it with its reason in `config/detekt/known.txt` or `KnownEntries.kt`.",
                            ),
                        ),
                ),
            ),
    )
