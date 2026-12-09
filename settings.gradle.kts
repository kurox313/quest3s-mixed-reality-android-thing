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

rootProject.name = "Roomtop"

include(":app")

// The community plugin runtime lives in its own module. It is included only once it exists,
// so the launcher and the plugin system can land in either order.
if (file("pluginhost/build.gradle.kts").exists()) {
    include(":pluginhost")
}
