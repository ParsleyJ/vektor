plugins {
    // not `kotlin-dsl`: its compiler plugin gives lambdas a receiver, and Detekt can't load compiler plugins
    `java-gradle-plugin`
    kotlin("jvm")
    id("knotary.lint")
}

group = "knotary.buildlogic"

val detektCli = configurations.create("detektCli") { isCanBeConsumed = false }
val pluginsUnderTest = configurations.create("pluginsUnderTest") { isCanBeConsumed = false }

// architecture-tests compiles these files too
kotlin.sourceSets.main { kotlin.srcDir("src/shared/kotlin") }

dependencies {
    implementation(gradleKotlinDsl())
    implementation(libs.asm)
    implementation(libs.kotlin.metadata.jvm)
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.detekt.api)
    compileOnly(libs.detekt.core)
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.compose.gradle.plugin)
    compileOnly(libs.compose.compiler.gradle.plugin)

    testImplementation(gradleTestKit())
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
    detektCli(libs.detekt.cli)
    pluginsUnderTest(libs.kotlin.gradle.plugin)
    pluginsUnderTest(libs.kotlin.serialization.gradle.plugin)
    pluginsUnderTest(libs.compose.compiler.gradle.plugin)
    pluginsUnderTest(libs.android.gradle.plugin)
}

// our plugins as a build gets them, and those they expect to find there
tasks.pluginUnderTestMetadata { pluginClasspath.setFrom(tasks.jar, configurations.runtimeClasspath, pluginsUnderTest) }

tasks.test {
    useJUnitPlatform()
    // the rules run in Detekt's own process, as they do in a build
    val detektClasspath = files(detektCli, sourceSets.main.get().output)
    inputs.files(detektClasspath).withPropertyName("detektClasspath")
    doFirst { systemProperty("knotary.detektClasspath", detektClasspath.asPath) }
    val repository = layout.projectDirectory.dir("..")
    inputs.files(repository.dir("config"), repository.dir("tools"))
    inputs.files(repository.file("gate.sh"), repository.file("gradle/libs.versions.toml"))
    systemProperty("knotary.repository", repository.asFile.canonicalPath)
    systemProperty("knotary.gradleHome", gradle.gradleUserHomeDir.path)
}

// the project's own plugins too, if it has them beside these
tasks.named("gate") { dependsOn(subprojects.map { "${it.path}:gate" }) }
tasks.named("fix") { dependsOn(subprojects.map { "${it.path}:fix" }) }

gradlePlugin {
    plugins {
        register("lint") {
            id = "knotary.lint"
            implementationClass = "knotary.buildlogic.KnotaryLintPlugin"
        }
        register("kmpCore") {
            id = "knotary.kmp.core"
            implementationClass = "knotary.buildlogic.KnotaryKmpCorePlugin"
        }
        register("kmpDomain") {
            id = "knotary.kmp.domain"
            implementationClass = "knotary.buildlogic.KnotaryKmpDomainPlugin"
        }
        register("kmpInbound") {
            id = "knotary.kmp.inbound"
            implementationClass = "knotary.buildlogic.KnotaryKmpInboundPlugin"
        }
        register("kmpInboundCompose") {
            id = "knotary.kmp.inbound.compose"
            implementationClass = "knotary.buildlogic.KnotaryKmpInboundComposePlugin"
        }
        register("kmpOutbound") {
            id = "knotary.kmp.outbound"
            implementationClass = "knotary.buildlogic.KnotaryKmpOutboundPlugin"
        }
        register("kmpSupermodule") {
            id = "knotary.kmp.supermodule"
            implementationClass = "knotary.buildlogic.KnotaryKmpSupermodulePlugin"
        }
        register("kmpApp") {
            id = "knotary.kmp.app"
            implementationClass = "knotary.buildlogic.KnotaryKmpAppPlugin"
        }
        register("graph") {
            id = "knotary.graph"
            implementationClass = "knotary.buildlogic.KnotaryGraphEnforcerPlugin"
        }
    }
}
