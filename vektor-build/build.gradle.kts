import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import org.jetbrains.kotlin.gradle.tasks.Kotlin2JsCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinCompileCommon
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile

plugins {
    id("convention.kmp-library")
}

// Ensure :vektor-core is fully configured before this project's afterEvaluate
// block looks up its compile tasks.
evaluationDependsOn(":vektor-core")

kotlin {
    // baseName for the iOS frameworks (per-module artifact name).
    // The frameworks themselves (isStatic) are declared by the convention
    // plugin; here we only reconfigure the already-created binaries — a
    // second `framework {}` call would collide ("binary already exists").
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorBuild" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.build"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.vektorCore)
            api(libs.kotlinx.collectionsImmutable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            implementation(projects.vektorTestSupport)
        }
    }
}

// ---- Friend-path wiring: grant vektor-build access to vektor-core internals ----
//
// Kotlin `internal` visibility does not cross Gradle subproject boundaries by
// default.  The mechanism that unlocks it is a per-target compiler flag pointing
// at the compiled output of the sibling compilation in :vektor-core:
//
//   JVM     → -Xfriend-paths=<jar>          (K2JVMCompilerArguments.friendPaths)
//   JS/Wasm → -Xfriend-modules=<klib-dir>   (CommonJsAndWasmCompilerArguments.friendModules)
//   Native  → -friend-modules=<klib-dir>    (K2NativeCompilerArguments.friendModules, no X prefix)
//
// KGP exposes no public API for cross-project friend wiring (associateWith()
// enforces same-target, same-project), so we wire it via freeCompilerArgs,
// establishing a task dependency so the core output always exists before we
// compile.
//
// The friend-path artifact must match what the target's classpath resolves:
//  • JVM/Android: a JAR (jvmJar / bundleAndroidMainClassesToCompileJar outputs)
//  • JS/WasmJs: the klib output directory (destinationDirectory of compileKotlinJs/WasmJs)
//  • iOS Native: the klib output directory (destinationDirectory of compileKotlinIos*)
//
// evaluationDependsOn(":vektor-core") above ensures core tasks exist when the
// afterEvaluate below resolves them.

afterEvaluate {
    val coreProject = project(":vektor-core")

    // JVM: friend-path must be the JAR that the classpath resolves.
    // -Xfriend-paths must match the classpath entry exactly.
    val coreJvmJar = coreProject.tasks.named("jvmJar", AbstractArchiveTask::class)
    tasks.named("compileKotlinJvm", KotlinCompile::class) {
        dependsOn(coreJvmJar)
        compilerOptions.freeCompilerArgs.add(
            coreJvmJar.flatMap { it.archiveFile }.map { "-Xfriend-paths=${it.asFile.absolutePath}" },
        )
    }

    // Metadata (commonMain klib): the metadata compilation resolves the
    // allMetadataJar as its classpath, so friend it too.
    val coreMetaJar = coreProject.tasks.named("allMetadataJar", AbstractArchiveTask::class)
    tasks.named("compileKotlinMetadata", KotlinCompileCommon::class) {
        dependsOn(coreMetaJar)
        compilerOptions.freeCompilerArgs.add(
            coreMetaJar.flatMap { it.archiveFile }.map { "-Xfriend-paths=${it.asFile.absolutePath}" },
        )
    }

    // JS: JS/IR compiler uses -Xfriend-modules (not -Xfriend-paths).
    // The classpath resolves the klib output directory, so friend that same dir.
    val coreCompileJs = coreProject.tasks.named("compileKotlinJs", Kotlin2JsCompile::class)
    tasks.named("compileKotlinJs", Kotlin2JsCompile::class) {
        dependsOn(coreCompileJs)
        compilerOptions.freeCompilerArgs.add(
            coreCompileJs
                .flatMap { it.destinationDirectory }
                .map { "-Xfriend-modules=${it.asFile.absolutePath}" },
        )
    }

    // WasmJs: same pattern as JS.
    val coreCompileWasmJs = coreProject.tasks.named("compileKotlinWasmJs", Kotlin2JsCompile::class)
    tasks.named("compileKotlinWasmJs", Kotlin2JsCompile::class) {
        dependsOn(coreCompileWasmJs)
        compilerOptions.freeCompilerArgs.add(
            coreCompileWasmJs
                .flatMap { it.destinationDirectory }
                .map { "-Xfriend-modules=${it.asFile.absolutePath}" },
        )
    }

    // iOS Arm64: Kotlin/Native uses -friend-modules (no X prefix).
    val coreCompileIosArm64 = coreProject.tasks.named("compileKotlinIosArm64", KotlinNativeCompile::class)
    tasks.named("compileKotlinIosArm64", KotlinNativeCompile::class) {
        dependsOn(coreCompileIosArm64)
        compilerOptions.freeCompilerArgs.add(
            coreCompileIosArm64
                .flatMap { it.destinationDirectory }
                .map { "-friend-modules=${it.asFile.absolutePath}" },
        )
    }

    // iOS Simulator Arm64: same pattern as Arm64.
    val coreCompileIosSimArm64 = coreProject.tasks.named("compileKotlinIosSimulatorArm64", KotlinNativeCompile::class)
    tasks.named("compileKotlinIosSimulatorArm64", KotlinNativeCompile::class) {
        dependsOn(coreCompileIosSimArm64)
        compilerOptions.freeCompilerArgs.add(
            coreCompileIosSimArm64
                .flatMap { it.destinationDirectory }
                .map { "-friend-modules=${it.asFile.absolutePath}" },
        )
    }

    // Android: the Android KMP compile task (compileAndroidMain) resolves its
    // classpath from the bundleAndroidMainClassesToCompileJar output — a
    // classes.jar produced by AGP at:
    //   build/intermediates/compile_library_classes_jar/androidMain/.../classes.jar
    //
    // The -Xfriend-paths value must match that classpath entry exactly.
    // BundleLibraryClassesJar is an AGP task, not an AbstractArchiveTask, so we
    // locate its output via the task's single output file.
    val coreAndroidBundleTask = coreProject.tasks.named("bundleAndroidMainClassesToCompileJar")
    tasks.named("compileAndroidMain", KotlinCompile::class) {
        dependsOn(coreAndroidBundleTask)
        val coreAndroidJarPath =
            coreAndroidBundleTask.map { task ->
                // BundleLibraryClassesJar's single output file lives in
                // build/intermediates/compile_library_classes_jar/...
                task.outputs.files
                    .single { it.extension == "jar" }
                    .absolutePath
            }
        compilerOptions.freeCompilerArgs.add(
            coreAndroidJarPath.map { "-Xfriend-paths=$it" },
        )
    }
}
