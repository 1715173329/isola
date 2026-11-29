import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The one version source (ADR-0003): `version` and `versionCode` in module/module.prop.
// `version=v3.0.0` gives versionName "3.0.0"; versionCode is copied as is.
val moduleProp: Map<String, String> =
    providers
        .fileContents(layout.projectDirectory.file("../../module/module.prop"))
        .asText
        .get()
        .lines()
        .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 } }
        .associate { (key, value) -> key.trim() to value.trim() }
val moduleVersionName: String =
    moduleProp["version"]
        ?.removePrefix("v")
        ?.takeIf { Regex("""\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?""").matches(it) }
        ?: throw GradleException("module/module.prop: version must look like v1.2.3 or v1.2.3-rc1")
val moduleVersionCode: Int =
    moduleProp["versionCode"]?.toIntOrNull()?.takeIf { it > 0 }
        ?: throw GradleException("module/module.prop: versionCode must be a positive integer")

// Robolectric's Android SDK jar, resolved by Gradle (so gradle/verification-metadata.xml pins
// its sha256) and handed to Robolectric in offline mode: the tests never download anything.
val robolectricSdk: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val robolectricSdkPath = layout.buildDirectory.dir("robolectric-sdk")
val robolectricSdkDir =
    tasks.register<Sync>("robolectricSdk") {
        from(robolectricSdk)
        into(robolectricSdkPath)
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
        // The package name is fixed for good once 3.0 ships (ADR-0003).
        applicationId = "io.github.nongfsq.isola"
        minSdk = 30
        targetSdk = 37
        versionCode = moduleVersionCode
        versionName = moduleVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        // JVM tests on the JUnit Platform: the plain ones on JUnit 6, as in :core (Android
        // calls are never stubbed: a test that reaches one fails instead of passing on a
        // default value), and the shared Compose UI tests on Robolectric (JUnit 4, vintage).
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnitPlatform()
            // Robolectric reads its SDK jar from here and never downloads (robolectricSdk below).
            it.dependsOn(robolectricSdkDir)
            it.inputs
                .files(
                    robolectricSdk,
                ).withPropertyName("robolectricSdk")
                .withNormalizer(ClasspathNormalizer::class.java)
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", robolectricSdkPath.get().asFile.absolutePath)
            // TealSchemeTest checks the theme against the design's generated scheme.
            val scheme = rootProject.layout.projectDirectory.file("../design/native/teal-scheme.json")
            it.inputs
                .file(scheme)
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .withPropertyName("tealScheme")
            it.systemProperty("isola.tealScheme", scheme.asFile.absolutePath)
        }
    }

    // The Compose UI tests run on the AVD and, through Robolectric, on the host in `check`.
    sourceSets {
        getByName("test").kotlin.directories.add("src/sharedTest/kotlin")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/kotlin")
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

    // The shared Compose UI tests on the host (Robolectric, JUnit 4 on the vintage engine).
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testRuntimeOnly(libs.junit.vintage.engine)
    robolectricSdk(libs.robolectric.sdk)

    // The same Compose UI tests, plus the root timing test, on a device (the AVD).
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
