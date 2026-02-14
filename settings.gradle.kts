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
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "BetaMuncher"
include(":app")
include(":core")

// Premium module is optional — only included if the private repo is cloned adjacent
val premiumDir = file("../betamuncher-premium/premium")
if (premiumDir.exists()) {
    include(":premium")
    project(":premium").projectDir = premiumDir
}
