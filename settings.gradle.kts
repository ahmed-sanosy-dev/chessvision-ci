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
        gradlePluginPortal()
        // The KSP plugin marker, from Google's mirror of Maven Central rather than from Maven Central itself.
        // Three CI runs in a row (50964879629, 50964908367, 50968704250) stopped at the first step with
        // "Plugin [id: 'com.google.devtools.ksp', version: '2.0.20-1.0.25'] was not found" after searching
        // Google, Maven Central and the Gradle Plugin Portal, while the same POM answered 200 from both
        // Maven Central and the Plugin Portal over plain HTTP at that moment. A second host for the one
        // artifact that failed keeps the build off a single resolver, and it is the same coordinates.
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            content {
                includeGroupByRegex("com\\.google\\.devtools.*")
            }
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ChessVision AI"
include(":app")
include(":boardlab")
