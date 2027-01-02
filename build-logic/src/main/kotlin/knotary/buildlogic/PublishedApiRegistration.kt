package knotary.buildlogic

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.Dependency
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.ModuleDependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.AttributeContainer
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.Usage
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

internal fun Project.registerPublishedApiChecks(): List<TaskProvider<PublishedApiTask>> {
    val multiplatform = extensions.findByType(KotlinMultiplatformExtension::class.java)
    if (multiplatform != null) {
        val checks = registerMultiplatformApiChecks(kotlin = multiplatform)
        return checks.ifEmpty {
            listOfNotNull(
                element =
                    registerSourceOnlyApiCheck(
                        apiConfigurations = kmpSourceApiConfigurations(kotlin = multiplatform),
                    ),
            )
        }
    }
    if (pluginManager.hasPlugin("com.android.library") || pluginManager.hasPlugin("com.android.application")) {
        return registerAndroidApiChecks()
    }
    val java = extensions.findByType(JavaPluginExtension::class.java)
    if (java != null) {
        return listOfNotNull(element = registerJvmApiCheck(java = java))
    }
    return listOfNotNull(
        element =
            registerSourceOnlyApiCheck(
                apiConfigurations =
                    configurations.filter { it.name.endsWith(suffix = "Api") && !it.name.contains(other = "Test") },
            ),
    )
}

private fun Project.registerJvmApiCheck(java: JavaPluginExtension): TaskProvider<PublishedApiTask>? {
    val main = java.sourceSets.getByName("main")
    val api = configurations.findByName("api") ?: return null
    val consumer =
        configurations.create("knotaryPublishedApiClasspath") {
            it.isCanBeConsumed = false
            it.isCanBeResolved = true
            it.extendsFrom(api)
            it.attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_API))
        }
    val verify =
        tasks.register("verifyPublishedApi", PublishedApiTask::class.java) {
            it.classes.from(main.output.classesDirs)
            it.compileClasspath.from(main.compileClasspath)
            it.consumerClasspath.from(consumer)
            it.apiDependencies.set(publishedDependencies(configurations = listOf(element = api)))
            it.modulePath.set(path)
            it.shownEdges.set(layout.buildDirectory.file("reports/knotary/published-api.txt"))
        }
    tasks.matching { it.name == "gate" }.configureEach { it.dependsOn(verify) }
    return verify
}

private fun Project.registerMultiplatformApiChecks(
    kotlin: KotlinMultiplatformExtension,
): List<TaskProvider<PublishedApiTask>> {
    val checks =
        kotlin.targets
            .filter {
                it.platformType == KotlinPlatformType.jvm || it.platformType == KotlinPlatformType.androidJvm
            }.mapNotNull { target ->
                val main = target.compilations.findByName("main") ?: return@mapNotNull null
                val suffix = target.name.replaceFirstChar { it.uppercase() }
                val apiConfigurations =
                    main.allKotlinSourceSets
                        .mapNotNull { configurations.findByName(it.apiConfigurationName) }
                        .distinctBy { it.name }
                val variantAttributes =
                    if (target.platformType == KotlinPlatformType.androidJvm) {
                        configurations.getByName(main.compileDependencyConfigurationName).attributes
                    } else {
                        null
                    }
                val consumer =
                    configurations.create("knotary${suffix}PublishedApiClasspath") {
                        it.isCanBeConsumed = false
                        it.isCanBeResolved = true
                        apiConfigurations.forEach { config -> it.extendsFrom(config) }
                        variantAttributes?.let { attributes -> it.attributes.copyFrom(source = attributes) }
                        it.attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_API))
                    }
                tasks.register("verifyPublishedApi$suffix", PublishedApiTask::class.java) {
                    it.classes.from(main.output.classesDirs)
                    it.dependsOn(main.compileTaskProvider)
                    it.compileClasspath.from(main.compileDependencyFiles)
                    it.consumerClasspath.from(consumer)
                    it.apiDependencies.set(
                        publishedDependencies(
                            configurations = apiConfigurations,
                            variantAttributes = variantAttributes,
                        ),
                    )
                    it.modulePath.set(path)
                    it.shownEdges.set(layout.buildDirectory.file("reports/knotary/published-api-$suffix.txt"))
                }
            }
    if (checks.isNotEmpty()) {
        val verify = tasks.register("verifyPublishedApi") { it.dependsOn(checks) }
        tasks.matching { it.name == "gate" }.configureEach { it.dependsOn(verify) }
    }
    return checks
}

private fun Project.registerAndroidApiChecks(): List<TaskProvider<PublishedApiTask>> {
    val checks =
        androidVariants().mapNotNull { variant ->
            val suffix = variant.replaceFirstChar { it.uppercase() }
            val compileTasks = androidCompileTasks(variant = variant)
            if (compileTasks.isEmpty()) {
                return@mapNotNull null
            }
            val apiConfigurations =
                listOfNotNull(configurations.findByName("api"), configurations.findByName("${variant}Api"))
                    .distinctBy { it.name }
            val compile = configurations.getByName("${variant}CompileClasspath")
            val consumer =
                configurations.create("knotary${suffix}PublishedApiClasspath") {
                    it.isCanBeConsumed = false
                    it.isCanBeResolved = true
                    apiConfigurations.forEach { config -> it.extendsFrom(config) }
                    it.attributes.copyFrom(source = compile.attributes)
                    it.attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_API))
                }
            tasks.register("verifyPublishedApi$suffix", PublishedApiTask::class.java) {
                compileTasks.forEach { compile ->
                    it.dependsOn(compile)
                    it.classes.from(compile.outputs.files)
                }
                it.compileClasspath.from(compile)
                it.consumerClasspath.from(consumer)
                it.apiDependencies.set(
                    publishedDependencies(configurations = apiConfigurations, variantAttributes = compile.attributes),
                )
                it.modulePath.set(path)
                it.shownEdges.set(layout.buildDirectory.file("reports/knotary/published-api-$suffix.txt"))
            }
        }
    if (checks.isNotEmpty()) {
        val verify = tasks.register("verifyPublishedApi") { it.dependsOn(checks) }
        tasks.matching { it.name == "gate" }.configureEach { it.dependsOn(verify) }
    }
    return checks
}

private fun Project.androidVariants(): List<String> {
    val variants =
        configurations
            .map { it.name }
            .filter { it.endsWith(suffix = "CompileClasspath") }
            .map { it.removeSuffix(suffix = "CompileClasspath") }
            .filterNot { it.contains(other = "Test") || it.contains(other = "test") }
            .distinct()
    val releases = variants.filter { it.lowercase().endsWith(suffix = "release") }
    return (
        if (releases.isNotEmpty()) {
            releases
        } else {
            variants
        }
    ).sorted()
}

private fun Project.androidCompileTasks(variant: String): List<Task> {
    val suffix = variant.replaceFirstChar { it.uppercase() }
    val names =
        setOf("compile${suffix}Kotlin", "compile${suffix}JavaWithJavac", "compile${suffix}Java")
    return tasks.matching { it.name in names }.toList()
}

private fun Project.kmpSourceApiConfigurations(kotlin: KotlinMultiplatformExtension): List<Configuration> {
    val fromSourceSets =
        kotlin.sourceSets
            .filterNot { it.name.contains(other = "Test") }
            .mapNotNull { configurations.findByName(it.apiConfigurationName) }
            .distinctBy { it.name }
    return fromSourceSets.ifEmpty {
        configurations.filter {
            (it.name == "api" || it.name.endsWith(suffix = "Api")) && !it.name.contains(other = "Test")
        }
    }
}

private fun Project.registerSourceOnlyApiCheck(
    apiConfigurations: List<Configuration>,
): TaskProvider<PublishedApiTask>? {
    if (apiConfigurations.isEmpty()) {
        return null
    }
    val verify =
        tasks.register("verifyPublishedApi", PublishedApiTask::class.java) {
            it.apiDependencies.set(publishedDependencies(configurations = apiConfigurations))
            it.compiled.set(false)
            it.modulePath.set(path)
            it.shownEdges.set(layout.buildDirectory.file("reports/knotary/published-api.txt"))
        }
    tasks.matching { it.name == "gate" }.configureEach { it.dependsOn(verify) }
    return verify
}

private fun Project.publishedDependencies(
    configurations: List<Configuration>,
    variantAttributes: AttributeContainer? = null,
): List<PublishedDependency> =
    configurations
        .flatMap { it.dependencies }
        .filter { isCheckableDependency(dependency = it) }
        .distinctBy { dependencyName(dependency = it) }
        .map { dependency ->
            newPublishedDependency(
                dependency = dependency,
                name = dependencyName(dependency = dependency),
                external = dependency !is ProjectDependency,
                variantAttributes = variantAttributes,
            )
        }

private fun Project.newPublishedDependency(
    dependency: Dependency,
    name: String,
    external: Boolean,
    variantAttributes: AttributeContainer?,
): PublishedDependency {
    val own =
        configurations.detachedConfiguration(dependency.copy()).apply {
            isTransitive = false
            variantAttributes?.let { attributes.copyFrom(source = it) }
            attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_API))
        }
    val closure =
        configurations.detachedConfiguration(dependency.copy()).apply {
            variantAttributes?.let { attributes.copyFrom(source = it) }
            attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_API))
        }
    return objects.newInstance(PublishedDependency::class.java).also {
        it.name.set(name)
        it.external.set(external)
        it.ownArtifacts.from(own)
        it.artifacts.from(closure)
    }
}

private fun AttributeContainer.copyFrom(source: AttributeContainer) {
    source.keySet().forEach { copyAttribute(source = source, key = it) }
}

private fun <T : Any> AttributeContainer.copyAttribute(
    source: AttributeContainer,
    key: Attribute<T>,
) {
    source.getAttribute(key)?.let { attribute(key, it) }
}

private fun dependencyName(dependency: Dependency): String =
    when (dependency) {
        is ProjectDependency -> dependency.path
        else -> "${dependency.group.orEmpty()}:${dependency.name}"
    }

private fun isCheckableDependency(dependency: Dependency): Boolean =
    when {
        dependency is ProjectDependency -> true

        dependency is ExternalModuleDependency ->
            dependency.group.isNotBlank() &&
                !dependency.isPlatformDependency() &&
                !dependency.isKotlinStdlib()

        else -> false
    }

private fun Dependency.isPlatformDependency(): Boolean {
    if (this !is ModuleDependency) {
        return false
    }
    val category = attributes.getAttribute(Category.CATEGORY_ATTRIBUTE) ?: return false
    return category.name == Category.REGULAR_PLATFORM || category.name == Category.ENFORCED_PLATFORM
}

private fun Dependency.isKotlinStdlib(): Boolean =
    group == "org.jetbrains.kotlin" && name.startsWith(prefix = "kotlin-stdlib")
