import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.FileTreeElement
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.testing.AbstractTestTask
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import java.io.File

// Convention plugin: the shared KMP target set + android library block that
// every :vektor-* library module needs. Modules add their own namespace,
// iOS framework baseName, sourceSets/dependencies, and (render only) extras.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    // The Analysis-API half of the detekt gate (issue #322). Unlike the KDoc /
    // complexity gate — a single root-project task over every module's *Main
    // source sets — this one has to live per module, because the rules it runs
    // need a real Kotlin compilation classpath. See the block at the bottom of
    // this file.
    id("dev.detekt")
}

// Single-source the Android SDK levels from gradle/libs.versions.toml
// (issue #282). The typed `libs` accessor is not visible inside a
// precompiled script plugin, so the catalog is reached through the
// VersionCatalogsExtension of the project this plugin is applied to.
val libs = the<VersionCatalogsExtension>().named("libs")

/** The catalog version [alias] as an Int, failing loud when absent or non-numeric. */
fun VersionCatalog.requiredIntVersion(alias: String): Int {
    val version =
        findVersion(alias).orElseThrow {
            IllegalStateException("version alias `$alias` missing from gradle/libs.versions.toml")
        }
    return version.requiredVersion.toIntOrNull()
        ?: error("version alias `$alias` (`$version`) is not an integer")
}

kotlin {
    // Explicit API mode, strict (issue #295). Every declaration reachable from
    // outside its module must state its visibility, and public functions /
    // properties must state their return type. The compiler — not review
    // convention — is now what stops an implementation detail from leaking
    // into the published surface, and it pairs with the `.api` dumps that
    // binary-compatibility-validator checks in `check`.
    // Applies to main compilations only; test sources are untouched.
    explicitApi()

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            isStatic = true
            // baseName set per-module.
        }
    }

    jvm()

    // executable() bundles the Skiko runtime for Compose UI tests (CMP-4906).
    js {
        browser {
            testTask {
                useKarma {
                    useChromeHeadless()
                    useConfigDirectory(rootProject.file("config/karma"))
                }
            }
        }
        binaries.executable()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            testTask {
                useKarma {
                    useChromeHeadless()
                    useConfigDirectory(rootProject.file("config/karma"))
                }
            }
        }
        binaries.executable()
    }

    androidLibrary {
        // namespace set per-module.
        compileSdk = libs.requiredIntVersion("android-compileSdk")
        minSdk = libs.requiredIntVersion("android-minSdk")

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }
}

// Compose composition tests (those in any `.composition.*` package) are
// excluded from EVERY default test task and opted back in with `-Pcomposition`
// (AbstractTestTask covers JVM `Test`, KotlinNativeSimulatorTest, and the
// JS/wasm browser test tasks — `Test` alone gates only the JVM, which is how
// the iOS-sim run ended up executing them). Historical note: the gate's
// original rationale — "Skiko's `waitForIdle` never settles outside a
// controlled environment" — was actually a Vektor recomposition-loop bug
// (composable defaults minting fresh produceState keys per pass); with that
// fixed, the suite is green headless on JVM and the iOS simulator in seconds.
// The gate remains opt-in via -Pcomposition on every target.
tasks.withType<AbstractTestTask>().configureEach {
    val composition = providers.gradleProperty("composition").isPresent
    if (!composition) {
        // AbstractTestTask has no filter(Action) overload (that's on the JVM
        // Test subtype), so configure the filter property directly.
        filter.isFailOnNoMatchingTests = false
        filter.excludeTestsMatching("*.composition.*")
    }
}

// ---- detekt: the Analysis-API gate (issue #322) ----------------------------
// detekt 2.0 marks 93 of its rules `RequiresAnalysisApi`, and
// `dev.detekt.core.RuleDescriptor` DEACTIVATES every one of them — silently,
// unless detekt's own `debug` flag is set — whenever a Detekt task runs in
// `light` analysis mode. `light` is the mode whenever the task has no
// `classpath`, which is exactly the root project's aggregate gate: it unions
// six modules' commonMain with every platform *Main source set, and no single
// coherent compilation classpath exists for that union. That is how
// `LongParameterList` stopped running in the 2.0 migration (#320 / #321).
//
// Restoring it means per-module tasks with real classpaths — and the detekt
// Gradle plugin already builds precisely those. Applied to a KMP project it
// registers a `detektMain<Target>` task for every JVM-ish target (`jvm`,
// `androidJvm`), taking `source` from that compilation's own source sets and
// `classpath` from the compilation output plus its compile libraries, which
// puts the task in `full` mode. No custom task type is needed here; this block
// only points the tasks at the right config and makes them reachable.
//
// The two gates run DISJOINT rule sets, so no finding is ever reported twice:
//   config/detekt/detekt.yml           root task,  light — KDoc + complexity
//   config/detekt/detekt-analysis.yml  these tasks, full — LongParameterList
//
// Coverage: a `main` compilation sees commonMain plus everything that
// platform's hierarchy pulls in, so `detektMainJvm` and `detektMainAndroid`
// together reach every *Main source set in the repo except
// vektor-samples/src/iosMain — detekt's Analysis API is JVM-only, so no detekt
// task can cover an Apple-exclusive source set at all. commonMain is analysed
// once per JVM-ish target; the duplicate findings share one baseline ID.
detekt {
    buildUponDefaultConfig = false
    config.setFrom(rootProject.files("config/detekt/detekt-analysis.yml"))
    baseline = rootProject.file("config/detekt/baseline-analysis.xml")
}

// Same trap the root gate documents (#307): Ant-style `exclude` patterns on a
// `SourceTask` match RELATIVE to each source root, so `**/build/**` would also
// eat `…/src/commonMain/kotlin/com/parsleyj/vektor/build/`, the package
// directory of the vektor-build DSL. Anchor on the absolute build-output
// directory instead — the only one reachable here, since a compilation's
// generated Kotlin source dirs always belong to its own project. The prefix is
// captured in a local so the Spec closes over a plain String (capturing the
// Project would break the configuration cache).
val gradleBuildOutputFilter: Spec<FileTreeElement> =
    run {
        val buildOutputPrefix =
            layout.buildDirectory
                .get()
                .asFile.absolutePath + File.separator
        Spec { element -> element.file.absolutePath.startsWith(buildOutputPrefix) }
    }

tasks.withType<DetektCreateBaselineTask>().configureEach { exclude(gradleBuildOutputFilter) }

tasks.withType<Detekt>().configureEach {
    exclude(gradleBuildOutputFilter)
    // Same report policy as the root gate: HTML only. The plugin turns all four
    // on by default, which would drop 4 files per task × 2 targets per module.
    reports {
        html.required.set(true)
        checkstyle.required.set(false)
        sarif.required.set(false)
        markdown.required.set(false)
    }
}

// `./gradlew detekt` and `./gradlew check` have to reach the new tasks, and
// this module's own plain `detekt` task is the free anchor for that: in a KMP
// module it is permanently NO-SOURCE (its default source roots are the
// JVM-layout src/{main,test}/{java,kotlin}, none of which exist here) and the
// plugin already wires it into this module's `check`. Hanging the full-mode
// tasks off it keeps the gate reachable under the same commands as before,
// without inventing a task name nobody would think to run.
kotlin.targets
    .matching { it.platformType == KotlinPlatformType.jvm || it.platformType == KotlinPlatformType.androidJvm }
    .configureEach {
        // Realize the `main` compilation: detekt registers its task from a
        // `compilations.configureEach` hook, so the task exists only once
        // something has asked for that compilation.
        compilations.getByName(KotlinCompilation.MAIN_COMPILATION_NAME)
        // Upstream's naming is `detekt` + capitalize(compilation + Target).
        // `named` throws if that ever changes, which is the failure mode we
        // want — the alternative is the gate quietly not running again.
        val analysisTaskName = "detektMain" + name.replaceFirstChar { firstChar -> firstChar.uppercase() }
        val analysisTask = project.tasks.named<Detekt>(analysisTaskName)
        project.tasks.named("detekt") { dependsOn(analysisTask) }
    }
