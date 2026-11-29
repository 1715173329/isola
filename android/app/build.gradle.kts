import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.nongfsq.isola"
    // Compose 1.13 (BOM 2026.11.01) needs compile SDK 37.1 or later.
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        // Placeholder until ADR-0003 settles the id and NA4.b reads the version
        // from module/module.prop.
        applicationId = "io.github.nongfsq.isola"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.0.0-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        // Plain JVM tests on JUnit 6, as in :core. Android calls are never stubbed here:
        // a test that reaches one fails instead of passing on a default value.
        unitTests.all {
            it.useJUnitPlatform()
            // TealSchemeTest checks the theme against the design's generated scheme.
            val scheme = rootProject.layout.projectDirectory.file("../design/native/teal-scheme.json")
            it.inputs
                .file(scheme)
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .withPropertyName("tealScheme")
            it.systemProperty("isola.tealScheme", scheme.asFile.absolutePath)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // These checks look up newer versions over the network or compare against
        // the newest SDK. Versions are pinned on purpose and change in their own
        // commits, so they would only add noise.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":root"))
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.core.splashscreen)
    implementation(libs.coroutines.android)
    debugImplementation(libs.compose.ui.tooling)

    // The JUnit 5+ flavour of kotlin.test; the JVM plugin picks it on its own, AGP does not.
    testImplementation(kotlin("test-junit5"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    // Compose UI tests run on a device (the AVD); `check` compiles them so they stay green.
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}

// The device-only Compose tests must at least compile on every `check`.
tasks.named("check") { dependsOn("assembleDebugAndroidTest") }

/**
 * Fails when a merged manifest declares android.permission.INTERNET. Isola makes no
 * network requests (AGENTS.md), and a dependency that adds the permission must be
 * caught here, not on the phone.
 */
abstract class CheckNoInternet : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        val file = manifest.get().asFile
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(file)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val found =
            listOf("uses-permission", "uses-permission-sdk-23").flatMap { tag ->
                val nodes = doc.getElementsByTagName(tag)
                (0 until nodes.length).mapNotNull { i ->
                    val element = nodes.item(i) as org.w3c.dom.Element
                    element.getAttributeNS(androidNs, "name").takeIf { it == "android.permission.INTERNET" }
                }
            }
        if (found.isNotEmpty()) {
            throw GradleException("android.permission.INTERNET is declared in the merged manifest $file")
        }
        marker.get().asFile.writeText("no INTERNET permission in $file\n")
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val task =
            tasks.register<CheckNoInternet>("check${name}NoInternet") {
                group = "verification"
                description = "Fails if the ${variant.name} merged manifest declares INTERNET."
                manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                marker.set(layout.buildDirectory.file("reports/no-internet/${variant.name}.txt"))
            }
        tasks.named("check") { dependsOn(task) }
    }
}
