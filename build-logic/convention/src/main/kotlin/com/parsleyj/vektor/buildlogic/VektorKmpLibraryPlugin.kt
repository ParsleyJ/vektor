package com.parsleyj.vektor.buildlogic

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/** Configures the existing VeKTor library targets and compilation conventions. */
public class VektorKmpLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(receiver = target) {
            pluginManager.apply("org.jetbrains.kotlin.multiplatform")
            pluginManager.apply("com.android.kotlin.multiplatform.library")
            pluginManager.apply("knotary.lint")

            val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
            extensions.configure<KotlinMultiplatformExtension> {
                explicitApi()
                listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
                    iosTarget.binaries.framework { isStatic = true }
                }
                jvm()
                js {
                    browser {
                        testTask { task ->
                            task.useKarma { karma ->
                                karma.useChromeHeadless()
                                karma.useConfigDirectory(dir = rootProject.file("config/karma"))
                            }
                        }
                    }
                    binaries.executable()
                }
                @OptIn(ExperimentalWasmDsl::class)
                wasmJs {
                    browser {
                        testTask { task ->
                            task.useKarma { karma ->
                                karma.useChromeHeadless()
                                karma.useConfigDirectory(dir = rootProject.file("config/karma"))
                            }
                        }
                    }
                    binaries.executable()
                }
            }
            checkNotNull(value = extensions.getByType<KotlinMultiplatformExtension>() as? ExtensionAware) {
                "Kotlin Multiplatform extension must support nested extensions"
            }.extensions
                .configure<KotlinMultiplatformAndroidLibraryExtension> {
                    compileSdk = libs.requiredIntVersion(alias = "android-compileSdk")
                    minSdk = libs.requiredIntVersion(alias = "android-minSdk")
                }
            tasks
                .withType<KotlinJvmCompile>()
                .matching { it.name.contains(other = "android", ignoreCase = true) }
                .configureEach { it.compilerOptions.jvmTarget.set(JvmTarget.JVM_11) }

            // Browser composition tests remain opt-in; the same switch applies to every target.
            tasks.withType<AbstractTestTask>().configureEach {
                if (!providers.gradleProperty("composition").isPresent) {
                    it.filter.isFailOnNoMatchingTests = false
                    it.filter.excludeTestsMatching("*.composition.*")
                }
            }
        }
    }
}

private fun VersionCatalog.requiredIntVersion(alias: String): Int {
    val version =
        findVersion(alias).orElseThrow {
            IllegalStateException("version alias `$alias` missing from gradle/libs.versions.toml")
        }
    return version.requiredVersion.toIntOrNull()
        ?: error(message = "version alias `$alias` (`$version`) is not an integer")
}
