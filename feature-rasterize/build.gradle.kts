import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.FileTree
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework
import javax.inject.Inject

plugins {
    id("convention.kmp-library")
    // Test mocks for constructor-injected collaborators (ADR-0030).
    alias(libs.plugins.mokkery)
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
        it.binaries.withType<Framework>().configureEach { baseName = "VektorFeatureRasterize" }
    }
    androidLibrary {
        namespace = "com.parsleyj.vektor.raster"
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.featureRasterize.inFacade)
            api(projects.featureRasterize.inPresentation)
            implementation(projects.featureRasterize.outRender)
            implementation(projects.sharedProject)
            implementation(projects.sharedRender)
            implementation(projects.infraDraw)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
            // Shared cross-module test helpers (TestColors, fixture DSL).
            implementation(projects.vektorTestSupport)
            implementation(projects.vektorCore)
            implementation(projects.sharedParse)
            implementation(projects.sharedProject)
        }
        jvmTest.dependencies {
            implementation(libs.ktoml.core)
            // Skiko native binaries for the current host. Required so JVM tests
            // can actually instantiate ImageBitmap (Skia-backed on JVM).
            implementation(composeDesktopHostRuntime())
        }
        jsTest { resources.srcDir(unpackSkikoWebRuntime) }
        wasmJsTest { resources.srcDir(unpackSkikoWebRuntime) }
    }
}

// Skia native binaries for the current host, without applying a Compose plugin.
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

// HeadlessJvmRasterizeTest uses ClassLoader.findLoadedClass (a protected
// JDK method) via reflection to prove that compose-runtime classes never
// load. Java 9+ requires --add-opens to make the method accessible to
// unnamed modules.
tasks.named<Test>("jvmTest") {
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
}

// Device tests on a connected Android device, opted in with `-PandroidDeviceTests=true`
// (run `connectedAndroidDeviceTest`). They reuse `commonTest`. Without that value the
// build is unchanged. Release AARs must come from a separate build without the flag.
val deviceTestMinSdk = 31

if (providers.gradleProperty("androidDeviceTests").orNull.toBoolean()) {
    kotlin {
        androidLibrary {
            // D8 rejects the spaces in common test names below API 31. The DSL has no
            // device-test minSdk, so this raises the whole library for the run; the
            // guard on `bundleAndroidMainAar` below stops it producing a release AAR.
            minSdk = deviceTestMinSdk
            // The "test" tree makes `androidDeviceTest` share `commonTest`.
            withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
                instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
        }
        sourceSets {
            getByName("androidDeviceTest") {
                dependencies {
                    implementation(libs.androidx.testRunner)
                    implementation(libs.androidx.testExt.junit)
                }
            }
        }
    }
    // The Compose resources plugin leaves this copy task's output unset for device tests,
    // and the tests use no Compose resources.
    tasks
        .matching {
            it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets"
        }.configureEach { enabled = false }
    tasks.matching { it.name == "bundleAndroidMainAar" }.configureEach {
        doFirst {
            throw GradleException(
                "-PandroidDeviceTests=true raises minSdk to 31 for device tests. " +
                    "Build the release AAR in a separate run without that flag.",
            )
        }
    }
}

// Library-mode publishes every module behind a lib; this module keeps the `vektor-` artifact prefix.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifactId = artifactId.replaceFirst(oldValue = "feature-rasterize", newValue = "vektor-feature-rasterize")
        }
    }
}
