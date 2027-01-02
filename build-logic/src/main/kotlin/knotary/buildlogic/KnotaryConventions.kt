package knotary.buildlogic

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import com.android.build.api.dsl.Lint
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.FileTree
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import java.io.File

internal val KnotaryJvmTarget: JvmTarget = JvmTarget.JVM_17

internal val Project.libsCatalog: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

/** The folder with `config/` in it. `build-logic` is a build of its own, so for that one it's the folder around it. */
internal val Project.repositoryDir: File
    get() =
        generateSequence(
            seed = rootDir,
        ) { it.parentFile }.firstOrNull { it.resolve(relative = DetektLedger.CONFIG).exists() }
            ?: rootDir

/** Its folder in the repository, written like a Gradle path: `:build-logic` for the root of that build. */
internal val Project.pathInRepository: String
    get() =
        ":" +
            projectDir.relativeTo(base = repositoryDir).invariantSeparatorsPath.replace(oldChar = '/', newChar = ':')

/** The Kotlin that Gradle compiles. What lies in the resources is data, such as planted offences. */
internal val Project.kotlinSources: FileTree
    get() = fileTree("src") { it.include("**/*.kt").exclude("*/resources/**") }

internal fun VersionCatalog.reqVersion(alias: String): String =
    findVersion(alias)
        .orElseThrow { IllegalStateException("Missing version '$alias' in libs.versions.toml") }
        .requiredVersion

internal fun Project.androidNamespaceFor(rootPrefix: String): String {
    val suffix =
        path
            .removePrefix(prefix = ":")
            .replace(oldChar = ':', newChar = '.')
            .replace(oldChar = '-', newChar = '_')
    return listOf(rootPrefix, suffix).filter { it.isNotEmpty() }.joinToString(separator = ".")
}

internal fun Project.configureKnotaryKmpBase(
    enableExplicitApi: Boolean = true,
    includeAndroidTarget: Boolean = true,
) {
    pluginManager.apply("org.jetbrains.kotlin.multiplatform")
    pluginManager.apply("knotary.lint")
    if (includeAndroidTarget) {
        addAndroidTarget()
    }

    extensions.configure<KotlinMultiplatformExtension> {
        jvm(name = "desktop")
        iosArm64()
        iosSimulatorArm64()
        addWasmTarget()
        if (enableExplicitApi) {
            explicitApi()
        }
        compilerOptions {
            allWarningsAsErrors.set(true)
            freeCompilerArgs.add("-Xexpect-actual-classes")
        }
        sourceSets.getByName("commonTest").dependencies {
            implementation(dependencyNotation = kotlin(simpleModuleName = "test"))
        }
    }

    pluginManager.withPlugin("org.jetbrains.compose") {
        extensions.configure<KotlinMultiplatformExtension> {
            targets.withType(KotlinJsIrTarget::class.java).configureEach { it.binaries.executable() }
        }
    }

    tasks.withType<KotlinJvmCompile>().configureEach { it.compilerOptions.jvmTarget.set(KnotaryJvmTarget) }

    // FV-05: JUnit 5's EPL-2.0 is on the license allowlist; kotlin("test") follows the platform of the test task
    tasks.withType<Test>().configureEach { it.useJUnitPlatform() }

    tasks.named("gate") {
        it.dependsOn("desktopTest")
        if (includeAndroidTarget) {
            it.dependsOn("lintAndroidMain", "compileAndroidMain", "testAndroidHostTest")
        }
    }
    tasks.named("gateFull") {
        it.dependsOn("gate")
        it.dependsOn("compileKotlinIosSimulatorArm64", "iosSimulatorArm64Test")
        it.dependsOn("compileKotlinWasmJs", "wasmJsTest")
    }
}

private fun Project.addAndroidTarget() {
    pluginManager.apply("com.android.kotlin.multiplatform.library")
    pluginManager.apply("com.android.lint")
    extensions.configure<Lint> {
        checkOnly += "NewApi"
        ignoreTestSources = true
    }
    val libs = libsCatalog
    val rootNs = providers.gradleProperty("knotary.package").orElse("knotary").get()
    checkNotNull(value = extensions.getByType<KotlinMultiplatformExtension>() as? ExtensionAware) {
        "Gradle gives every extension its extensions"
    }.extensions
        .configure<KotlinMultiplatformAndroidLibraryExtension> {
            namespace = androidNamespaceFor(rootPrefix = rootNs)
            compileSdk {
                version =
                    release(version = libs.reqVersion(alias = "android-compileSdk").toInt()) {
                        minorApiLevel = libs.reqVersion(alias = "android-compileSdkMinor").toInt()
                    }
            }
            minSdk = libs.reqVersion(alias = "android-minSdk").toInt()
            withHostTest {}
        }
}

@OptIn(ExperimentalWasmDsl::class)
private fun KotlinMultiplatformExtension.addWasmTarget() {
    wasmJs {
        browser {
            testTask { task ->
                task.useKarma {
                    useChromeHeadless()
                    useConfigDirectory(dir = task.project.rootProject.file("config/karma"))
                }
            }
        }
    }
}
