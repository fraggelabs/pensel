pluginManagement {
    includeBuild("build-logic")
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

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "Pensel"

include(":app")
include(":core:designsystem")
include(":core:model")
include(":core:engine")
include(":core:storage")
include(":core:sync")
include(":core:billing")
include(":feature:gallery")
include(":feature:canvas")
include(":baselineprofile")
