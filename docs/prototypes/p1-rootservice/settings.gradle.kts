// Probe P1 (disposable). Not part of the product build; see RESULTS.md.
pluginManagement {
    repositories {
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // libsu is published only on JitPack (owner approved 2026-11-29); only libsu's group may come from it.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.topjohnwu.libsu") }
        }
    }
}
rootProject.name = "p1-rootservice"
include(":app")
