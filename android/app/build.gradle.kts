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
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}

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
