import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.FileTree
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import javax.inject.Inject

plugins {
    id("convention.kmp-library")
}

val skikoWebRuntime = configurations.create("skikoWebRuntime") {
    isCanBeConsumed = false
}

dependencies {
    add(skikoWebRuntime.name, libs.skiko.webRuntime)
}

val unpackSkikoWebRuntime = tasks.register<Sync>("unpackSkikoWebRuntime") {
    from(skikoWebRuntime.elements.map(objects.newInstance<SkikoArchives>()::unpack))
    into(layout.buildDirectory.dir("skiko-web-test-runtime"))
}

abstract class SkikoArchives {
    @get:Inject
    abstract val archives: ArchiveOperations

    fun unpack(files: Set<FileSystemLocation>): List<FileTree> = files.map { archives.zipTree(it.asFile) }
}

kotlin {
    // What the modules share among themselves (`@InternalVektorApi`).
    compilerOptions {
        optIn.add("com.parsleyj.vektor.document.InternalVektorApi")
    }

    // baseName for the iOS frameworks (per-module artifact name).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.withType<Framework>().configureEach { baseName = "VektorInfraDraw" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.infra.draw"
    }

    // `skikoMain` is a custom intermediate source set shared by every
    // Skiko-backed target (JVM, iOS, JS, WASM).
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("skiko") {
                withJvm()
                withJs()
                withWasmJs()
                withIos()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.coreDocument)
            implementation(projects.coreScene)
            api(libs.compose.uiGraphics)
            api(libs.compose.uiGeometry)
            api(libs.compose.uiText)
            api(libs.compose.uiUnit)
            implementation(libs.compose.uiUtil)
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
        }
        jvmTest.dependencies {
            implementation(composeDesktopHostRuntime())
        }
        jsTest { resources.srcDir(unpackSkikoWebRuntime) }
        wasmJsTest { resources.srcDir(unpackSkikoWebRuntime) }
    }
}

// Skia native binaries for the current host, without applying a Compose plugin:
// the windowless UI kit must stay free of Compose plugins (LP-01).
fun composeDesktopHostRuntime(): String {
    val hostOs: String = System.getProperty("os.name").lowercase()
    val hostArch: String = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"
    val skikoHost: String =
        when {
            hostOs.contains("mac") -> "macos-$hostArch"
            hostOs.contains("windows") -> "windows-$hostArch"
            else -> "linux-$hostArch"
        }
    return "org.jetbrains.compose.desktop:desktop-jvm-$skikoHost:${libs.versions.composeMultiplatform.get()}"
}

// Library-mode publishes every module behind a lib; this is an internal module.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "infra-draw", newValue = "vektor-infra-draw")
        }
    }
}
