package knotary.buildlogic.rules

/** `.claude/rules/pack-compose-ui.md`. */
internal val packComposeUi: RuleFile =
    RuleFile(
        name = "pack-compose-ui",
        title = "Optional Pack: Compose UI (`compose-ui`)",
        paths =
            listOf(
                "**/in-presentation/**",
                "**/app/**",
                "**/app-*/**",
                "**/infra-*/**",
            ),
        sections =
            listOf(
                element =
                    Section(
                        text =
                            listOf(
                                element =
                                    "Enable this pack for projects using Jetpack Compose or Compose Multiplatform.",
                            ),
                        rules =
                            listOf(
                                Rule(
                                    id = "UI-01",
                                    title = "Compose Confinement (`LP-01` Specialization)",
                                    statement =
                                        listOf(
                                            "`@Composable`, `androidx.compose.*`, and `org.jetbrains.compose.*` dependencies/plugins are permitted only in `:in-presentation`, `infra-*` modules marked `uiKit()` in the `knotary { }` block of the root `build.gradle.kts`, `:app` / `:app-*`, and library-mode `lib-*` roots and samples.",
                                            "Strictly banned in `:domain`, `:in-facade`, non-UI `:in-*`, `:out-*`, and `core-*`.",
                                            "The one exception is drawing without a window: every `:out-*` may use the packages `androidx.compose.ui.graphics`, `androidx.compose.ui.geometry`, `androidx.compose.ui.text` and `androidx.compose.ui.unit`, from the libraries `ui-graphics`, `ui-geometry`, `ui-text`, `ui-unit` and `ui-skiko`.",
                                            "An `:out-*` may depend on an `infra-*` module marked `uiKit()` only when every Compose dependency of that uiKit and of every project module it depends on, directly or transitively, is windowless, and none applies a Compose plugin; a uiKit with any non-windowless dependency stays banned from `:out-*`.",
                                            "The rest stays banned there: `@Composable`, the Compose compiler plugin, `runtime`, `foundation`, `material*`, `ui.platform`, `ui.layout`, `ui.input`, everything marked `InternalComposeUiApi`, and the library `ui`, which has UI functions in the package `ui.graphics`.",
                                        ),
                                    why =
                                        "Compose outside the presentation layer ties logic to one UI framework and its runtime.",
                                    check =
                                        "`build-logic` + Konsist. Left to a reviewer: an opt-in to `InternalComposeUiApi` in a build file.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move Compose code into `:in-presentation`, an `infra-*` module marked `uiKit()`, `:app` or `:app-*`; in `:out-*` use only `ui.graphics`, `ui.geometry`, `ui.text` and `ui.unit` from `ui-graphics`, `ui-geometry`, `ui-text`, `ui-unit` and `ui-skiko`, depend only on windowless UI kits, and use nothing there marked `InternalComposeUiApi`.",
                                ),
                                Rule(
                                    id = "UI-02",
                                    title = "Zero Compose State Containers in Domain/Core (`ST-01` Specialization)",
                                    statement =
                                        listOf(
                                            element =
                                                "Ban `mutableStateOf` and Compose runtime snapshot types inside `:domain` and `core-*`.",
                                        ),
                                    why = "Compose snapshot state in the core is mutable state with UI semantics.",
                                    check =
                                        "Konsist as `UI-01` and as `ST-01`.",
                                    lane = Lane.Module,
                                    fix =
                                        "Expose plain values or a `Flow` from `:domain` and `core-*`, and keep Compose state in the presentation layer.",
                                ),
                                Rule(
                                    id = "UI-03",
                                    title = "Callback-Inverted Navigation (`LP-07` Specialization)",
                                    statement =
                                        listOf(
                                            "Global `AppRoute` hierarchies live exclusively in app modules (`tier(SupermoduleTier.APP)`): `:app`, `:app-*` or a sample app such as `:sample`.",
                                            "Every `feature-*:in-presentation` Destination (or screen, where there is none) accepts typed navigation exit callbacks wired by `:app` to a navigation supermodule (`infra-navigation`) and never imports sibling features or `AppRoute`.",
                                        ),
                                    why = "A feature that knows the global routes can't be reused or tested alone.",
                                    check =
                                        "`build-logic` as `SM-01`, which keeps features from depending on each other or on `:app`; Konsist keeps `AppRoute` in an app module (`tier(SupermoduleTier.APP)`). Left to a reviewer: the typed exit callbacks.",
                                    lane = Lane.Module,
                                    fix =
                                        "Keep `AppRoute` in an app module (`tier(SupermoduleTier.APP)`), give the Destination (or the screen, where there is none) typed exit callbacks instead of imports of sibling features or `AppRoute`, and let `:app` wire them to a navigation supermodule (`infra-navigation`).",
                                ),
                                Rule(
                                    id = "UI-05",
                                    title = "App-Lifetime Work Outlives Its ViewModel",
                                    statement =
                                        listOf(
                                            element =
                                                "A ViewModel that starts work on an injected app-lifetime scope never owns the state or `Job` of that work.",
                                        ),
                                    why =
                                        "The ViewModel dies with its screen while the work goes on: state or a `Job` held there is lost or leaks when the screen is made again.",
                                    check =
                                        "Repo trigger: a ViewModel, also one whose base class the project declares, that takes a `CoroutineScope` and calls `launch` or `async` on it or passes it to `launchIn`, `stateIn` or `shareIn`, cleared by an approved verdict.",
                                    lane = Lane.Repo,
                                    fix =
                                        "Move the state and the `Job` of that work into a holder that lives as long as the scope, and let the ViewModel observe it, or record an approved verdict.",
                                    trigger = true,
                                ),
                                Rule(
                                    id = "UI-06",
                                    title = "Input Parity",
                                    statement =
                                        listOf(
                                            "Whatever hover or focus shows or enables has a touch equivalent.",
                                            "Each such behaviour has a test that runs it with a mouse and with a " +
                                                "finger and checks the end of the gesture too.",
                                        ),
                                    why =
                                        "A control that only a mouse or a keyboard can reach is missing on a phone, " +
                                            "and a gesture that never ends leaves the screen stuck.",
                                    check =
                                        "Repo trigger: a file using `hoverable`, `collectIsHoveredAsState`, " +
                                            "`PointerEventType.Enter`/`Exit`, `onFocusChanged` or `onFocusEvent`, " +
                                            "cleared by one test function of its module that drives the same " +
                                            "composable (or the public caller of a private one, in the same file; " +
                                            "or, for a use outside a composable, a non-private composable of the " +
                                            "same module that calls the helper, directly or through other functions " +
                                            "of the module) with both `performMouseInput` and `performTouchInput`, " +
                                            "or by an approved verdict.",
                                    lane = Lane.Repo,
                                    fix =
                                        "Give the hover or focus behaviour a touch equivalent and test it with a " +
                                            "mouse and with a finger, up to the end of the gesture, or record an " +
                                            "approved verdict.",
                                    trigger = true,
                                ),
                            ),
                    ),
            ),
    )
