plugins {
    `kotlin-dsl`
}

dependencies {
    // Plugin MARKER artifacts so `id("...")` in the precompiled script
    // plugin resolves. Coordinates derived from the root version catalog
    // to keep KGP/AGP versions single-sourced.
    implementation(libs.plugins.kotlinMultiplatform.toDep())
    implementation(libs.plugins.androidMultiplatformLibrary.toDep())
}

// Helper to turn a catalog plugin reference into its marker artifact
// coordinate (id:id.gradle.plugin:version).
fun org.gradle.api.provider.Provider<org.gradle.plugin.use.PluginDependency>.toDep() =
    map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }
