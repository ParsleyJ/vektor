package knotary.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class KnotaryKmpCorePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = true)
    }
}

class KnotaryKmpDomainPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = true)
        val libs = target.libsCatalog
        target.extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                implementation(dependencyNotation = libs.findLibrary("kotlinx-coroutines-core").get())
            }
        }
    }
}

class KnotaryKmpInboundPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = true)
        val libs = target.libsCatalog
        target.extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                implementation(dependencyNotation = libs.findLibrary("kotlinx-coroutines-core").get())
            }
        }
    }
}

class KnotaryKmpInboundComposePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = true)
        target.pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        target.pluginManager.apply("org.jetbrains.compose")
        val libs = target.libsCatalog
        target.extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                implementation(dependencyNotation = libs.findLibrary("compose-runtime").get())
                implementation(dependencyNotation = libs.findLibrary("kotlinx-coroutines-core").get())
            }
        }
    }
}

class KnotaryKmpOutboundPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = true)
        val libs = target.libsCatalog
        target.extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                implementation(dependencyNotation = libs.findLibrary("kotlinx-coroutines-core").get())
            }
        }
    }
}

class KnotaryKmpSupermodulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = true)
    }
}

class KnotaryKmpAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.configureKnotaryKmpBase(enableExplicitApi = false)
    }
}
