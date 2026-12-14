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

rootProject.name = "DynamicCore"
include(":app", ":core", ":onboarding", ":features:lyrics", ":features:football", ":features:location", ":features:water", ":features:weather", ":features:tracker", ":wear")
