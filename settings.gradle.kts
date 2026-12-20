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
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ProjetoCamera"

include(":core-color", ":core-image")
// -PcoreOnly=true builds only the pure-Kotlin color engine (no Android SDK needed).
if (providers.gradleProperty("coreOnly").orNull != "true") {
    include(":core-gl", ":core-ui", ":gallery", ":core-capture", ":probe", ":studio", ":camera", ":photo", ":app")
}
