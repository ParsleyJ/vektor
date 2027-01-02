package knotary.buildlogic

import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.KotlinMultiplatformAndroidDeviceTestCompilation
import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import java.io.File

/** The folders that a device test package compiles: a project may add any folder, such as `src/gpuTest/kotlin`. */
internal fun Project.deviceTestFolders(): List<String> =
    (multiplatformDeviceTestFolders() + androidTestFolders())
        .map { it.relativeTo(base = rootDir).invariantSeparatorsPath }
        .distinct()
        .sorted()

/** A multiplatform module's device test compilations, with the source sets they build on. */
private fun Project.multiplatformDeviceTestFolders(): List<File> {
    val kotlin = extensions.findByName("kotlin")
    val multiplatformAndroid = pluginManager.hasPlugin("com.android.kotlin.multiplatform.library")
    if (kotlin !is KotlinMultiplatformExtension || !multiplatformAndroid) {
        return emptyList()
    }
    return kotlin.targets
        .flatMap { it.compilations }
        .filter { isDeviceTest(compilation = it) }
        .flatMap { it.allKotlinSourceSets }
        .flatMap { it.kotlin.srcDirs }
}

/** Apart, so that a build without the multiplatform Android plugin never loads its class. */
private fun isDeviceTest(compilation: KotlinCompilation<*>): Boolean =
    compilation is KotlinMultiplatformAndroidDeviceTestCompilation

/** An Android app's or library's `androidTest` source sets, a variant's too, whichever plugin compiles their Kotlin. */
private fun Project.androidTestFolders(): List<File> =
    extensions.findByName("android")?.let { androidTestFoldersOf(project = this, android = it) }.orEmpty()

/** Apart, so that a build without an Android plugin never loads its classes. */
private fun androidTestFoldersOf(
    project: Project,
    android: Any,
): List<File> =
    when (android) {
        is CommonExtension ->
            android.sourceSets
                .filter { it.name.startsWith(prefix = "androidTest") }
                .flatMap { it.kotlin.directories + it.java.directories }
                .map { project.file(it) }

        else -> emptyList()
    }
