// Pure Kotlin/JVM: the rule-file tree, the engine CONTROL-API parser and the
// domain rules. No Android dependencies, so every test runs on the JVM.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
}

lint {
    abortOnError = true
    warningsAsErrors = true
    disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    // The round-trip tests read the fictional rule files in the repository's dev/.
    val devDir = rootProject.layout.projectDirectory.dir("../dev")
    inputs.dir(devDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("devFixtures")
    systemProperty("isola.devDir", devDir.asFile.absolutePath)
}
