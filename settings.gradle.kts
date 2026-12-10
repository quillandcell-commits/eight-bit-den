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

rootProject.name = "8-Bit Den"

include(":app")
// The FCEUmm NES / Famicom emulator core (GPLv2+), built as its own native library. See core-fceumm/README.txt.
include(":core-fceumm")
