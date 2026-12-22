pluginManagement {
    repositories {
        google()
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

rootProject.name = "mangabaka-recs"

// The app's source API (tachiyomix), compile-only. See stub/README.md.
include(":stub")
include(":extension")
include(":anime-stub")
include(":anime-extension")
