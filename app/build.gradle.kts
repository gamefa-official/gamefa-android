plugins {
    id("com.android.application")
}

// The version: -Pversion=1.2.3 (the release workflow passes the tag's), else 0.1.0. The version
// code grows with it (1.2.3 -> 10203), so a newer release always installs over an older one.
val appVersion = (findProperty("version") as String?)?.takeIf { it != "unspecified" } ?: "0.1.0"
val appVersionCode = appVersion.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }

// Release signing, from the environment (the release workflow sets these from the repository's
// secrets): the keystore's path, its password, the key's alias and the key's password.
val releaseKeystore = System.getenv("ANDROID_KEYSTORE")?.takeIf { it.isNotBlank() }

// The native libraries (chiaki-ng for PS Remote Play, and the shared Rust core) are built apart,
// on Linux, by native/build.sh (Docker locally, Ubuntu in CI), into native/out/jniLibs/<abi>/.
// Without them the app still builds: PS Remote Play then says it isn't in this build, and the
// translation uses the stand-in core.
val nativeLibs = rootProject.file("native/out/jniLibs")

// -PrequireNative: fail if the native libraries are missing (CI and release builds)
if (findProperty("requireNative") != null) {
    for (lib in listOf("libchiaki-jni.so", "libvi_translator_ffi.so")) {
        val so = nativeLibs.resolve("arm64-v8a/$lib")
        if (!so.exists()) throw GradleException("$so is missing: run native/build.sh first (VIT_CORE_DIR for the core)")
    }
}

android {
    namespace = "app.vitranslator.phone"
    compileSdk = 36

    defaultConfig {
        // gamefa: its own package, so it installs next to the original app
        applicationId = "com.gamefa.translator"
        // gamefa: the translation server (gtr, Amsterdam); each member's own key comes from the login
        buildConfigField("String", "GTR_URL", "\"https://app.gamefa.com\"")
        // Android 8.0: PixelCopy of a window (the Xbox player) and the decoder writing to an ImageReader
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        ndk {
            // (owner 2026-12-05: "phones only, cheap ones too"): 64-bit phones and 32-bit Android (Poco C31, Redmi 9A/9C); no emulator (x86_64); native/build.sh builds the same ones
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add(nativeLibs.path)
        }
    }

    // Two builds of the same app (the same version, key and package name):
    //   github: the APK on GitHub Releases, which updates itself from them (Updater)
    //   play:   the app bundle for Google Play, which Play updates; Play forbids an app that updates
    //           itself, and REQUEST_INSTALL_PACKAGES, so this one has neither (src/play/AndroidManifest.xml)
    buildFeatures {
        buildConfig = true
    }
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("int", "TEST_BUILD", "0")
            buildConfigField("boolean", "SELF_UPDATE", "true")
            buildConfigField("boolean", "TEST_APP", "false")
            buildConfigField("String", "TEST_GTR", "\"\"")
        }
        create("play") {
            dimension = "store"
            buildConfigField("int", "TEST_BUILD", "0")
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "TEST_APP", "false")
            buildConfigField("String", "TEST_GTR", "\"\"")
        }
        // gamefa (owner 2026-11-25: "the test version should not update the old one; a separate app on the phone with an
        // icon of another colour"): its own package beside Gamefa, «Gamefa Test», an orange icon, no update of any kind
        create("beta") {
            dimension = "store"
            applicationIdSuffix = ".test"
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "TEST_APP", "true")
            // (owner 2026-11-27: "Gamefa Test updates itself from its own menu"): every test build is the same version,
            // so it has its own number (the GitHub run number), compared with dl/test/test.json's "build"
            buildConfigField("int", "TEST_BUILD", (findProperty("testBuild") as String?)?.toIntOrNull()?.toString() ?: "0")
            // (G3, owner 2026-11-29: testgamefa can talk to the test server, gtr-test on gamefa.net): its address from the
            // build machine only (-PtestGtr), never in the code
            buildConfigField("String", "TEST_GTR", "\"" + ((findProperty("testGtr") as String?) ?: "") + "\"")
        }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    packaging {
        jniLibs {
            // (the native libraries are extracted, so a PS5 session can load them from a service)
            useLegacyPackaging = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // on-device text recognition, Latin script, bundled in the APK (no download from Play services)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // the shared core's UniFFI bindings (app.vitranslator.core) call its library through JNA
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
