pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        // libsu is published only on JitPack (owner approved 2026-11-29). Only its group may
        // come from there, and nothing else may: gradle/verification-metadata.xml pins sha256.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.topjohnwu.libsu") }
        }
    }
}

rootProject.name = "isola"

include(":app", ":core", ":root")
// Planned (ADR-0001): ":baselineprofile" (NA5).
