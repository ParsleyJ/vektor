package knotary.buildlogic.rules

/** `.claude/rules/gradle-build.md`. */
internal val gradleBuild: RuleFile =
    RuleFile(
        name = "gradle-build",
        title = "Gradle Build-Graph Hygiene (`KM-03..04`)",
        paths =
            listOf(
                "**/*.kts",
                "**/build-logic/**",
            ),
        sections =
            listOf(
                element =
                    Section(
                        rules =
                            listOf(
                                Rule(
                                    id = "KM-03",
                                    title = "Version Catalog & Minimal `api(...)` Hygiene",
                                    statement =
                                        listOf(
                                            "Pin every dependency version exclusively in `gradle/libs.versions.toml` (zero inline version strings in any `*.gradle.kts`, also in those of `build-logic`).",
                                            "Declare `api(...)` only on supermodule root `:X → :X:in-*` facades (and explicitly justified `core-*` re-exports); use `implementation(...)` everywhere else.",
                                        ),
                                    why =
                                        "One version catalog and narrow `api(...)` keep the build reproducible and every compile classpath small.",
                                    check =
                                        "`build-logic` + Konsist, which reads the build files as text: `group:name:version` in any string except a program's `args(…)`, and versions of plugins, `kotlin(…)` and `version { … }`. Left to a reviewer: a version that is put together or comes from somewhere else, plugins in `settings.gradle.kts`, which can't use the catalog, and `group = …, name = …, version = …`, because `version =` is also how a project writes its own version.",
                                    lane = Lane.Module,
                                    fix =
                                        "Move the version into `gradle/libs.versions.toml`, and turn `api(...)` into `implementation(...)` except a root's on its own `:in-*` and a justified `core-*` re-export.",
                                ),
                                Rule(
                                    id = "KM-04",
                                    title = "Gradle Configuration-Cache & Build-Cache Compliance",
                                    statement =
                                        listOf(
                                            element =
                                                "Every custom `build-logic` task must declare explicit `@InputFiles`/`@OutputDirectory` (or `@Input`/`@OutputFile`) annotations and pass with `--configuration-cache` enabled.",
                                        ),
                                    why =
                                        "A task without declared inputs and outputs breaks caching and gives stale builds.",
                                    check = "`./gate.sh`.",
                                    lane = Lane.Module,
                                    fix =
                                        "Annotate every input and output of the task, and build with `--configuration-cache`.",
                                ),
                            ),
                    ),
            ),
    )
