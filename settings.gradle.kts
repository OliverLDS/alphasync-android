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
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content {
                includeModuleByRegex("org[.]jetbrains[.]kotlinx", "kotlinx-coroutines-.*")
                includeModule("com.squareup", "javawriter")
                includeGroup("org.hamcrest")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "AlphaSync"
include(":app")
