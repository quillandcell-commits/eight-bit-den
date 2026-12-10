// :core-fceumm - the FCEUmm libretro emulator core (NES / Famicom / FDS), isolated in its own module.
//
// License: GNU GPL v2 or later (FCEUmm). Contains no app code: it only compiles
// third_party/libretro-fceumm into libfceumm_libretro.so. The app loads it at runtime
// (dlopen) through the libretro C API.
plugins {
    id("com.android.library")
}

android {
    namespace = "com.quillandcell.eightbitden.core.fceumm"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        ndk {
            // arm64 / armv7 = real phones and TV boxes; x86_64 = the Android Studio emulator
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                // Must match the app module (one shared C++ runtime per app).
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
