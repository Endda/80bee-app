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
        // JitPack only for spake2-android (wireless ADB pairing), used by the vendored :libadb module.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.MuntashirAkon.spake2-java") }
        }
    }
}
rootProject.name = "80bee"
include(":app")
include(":adblib")
include(":libadb")
