plugins {
    id("com.android.application")
}

// The version: -Pversion=1.2.3 (the release workflow passes the tag's), else "dev" (a development
// build: the app shows "vdev" and never offers itself an update). The version code grows with it
// (1.2.3 -> 102030; gamefa: the last digit is for the same version once more under a higher number, with which a player
// goes back from a beta: jobs/beta.sh), so a newer release always installs over an older one; a dev build's is 1.
val appVersion = (findProperty("version") as String?)?.takeIf { it != "unspecified" } ?: "dev"
val appVersionCode = if (appVersion == "dev") 1 else appVersion.split(".").map { it.toInt() }.let { (a, b, c) -> (a * 10000 + b * 100 + c) * 10 }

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
    for (abi in listOf("arm64-v8a", "armeabi-v7a")) for (lib in listOf("libchiaki-jni.so", "libvit-uvc.so", "libvit-jpeg.so", "libgf-ocr.so", "libvi_translator_ffi.so")) {
        val so = nativeLibs.resolve("$abi/$lib")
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
        buildConfigField("String", "GTR_URL", "\"https://app.diginoy.com\"")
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
    val tvPublic = project.hasProperty("tvPublic")
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("int", "TEST_BUILD", "0")
            buildConfigField("boolean", "SELF_UPDATE", "true")
            buildConfigField("boolean", "TEST_APP", "false")
            buildConfigField("String", "TEST_GTR", "\"\"")
            buildConfigField("boolean", "TV_APP", "false")
        }
        create("play") {
            dimension = "store"
            buildConfigField("int", "TEST_BUILD", "0")
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "TEST_APP", "false")
            buildConfigField("String", "TEST_GTR", "\"\"")
            buildConfigField("boolean", "TV_APP", "false")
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
            buildConfigField("boolean", "TV_APP", "false")
        }
        // gamefa (owner 2026-12-24: "a version only for the TV, the player logs in with their number and needs no phone and
        // nothing else; Android TV 8 and newer"): the same app with its own screens for a TV's remote (src/tv), a separate
        // app. For now a test build only: its own package and name, no update
        create("tv") {
            dimension = "store"
            // (-PtvPublic: the one for everyone, with its own name, id and updates; else testgamefa TV)
            applicationIdSuffix = if (tvPublic) ".tv" else ".tv.test"
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "TEST_APP", (!tvPublic).toString())
            buildConfigField("int", "TEST_BUILD", (findProperty("testBuild") as String?)?.toIntOrNull()?.toString() ?: "0")
            buildConfigField("String", "TEST_GTR", "\"\"")
            buildConfigField("boolean", "TV_APP", "true")
        }
    }
    sourceSets.getByName("tv").res.srcDir(if (tvPublic) "src/tvPublic/res" else "src/tvTest/res")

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
            // (0.6.16, 2026-12-16: compressed in the APK, 134 -> ~64 MB to download; Android puts this phone's own set beside it
            // at the install, so the room it takes is about the same)
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // on-device text recognition, Latin script, bundled in the APK (no download from Play services)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // on-device translation (the free offline translator): its language models download on first use
    implementation("com.google.mlkit:translate:17.0.3")
    // F246: Google's newest open model on the phone (Gemma 4 E2B, run/Gemma.kt); its libraries are 64-bit only and not in the TV's app
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    // the shared core's UniFFI bindings (app.vitranslator.core) call its library through JNA
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    // gamefa 0.6.6 (F149): TLS 1.3 on Android 8 and 9, which have only 1.2 themselves (see Tls.kt)
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    // Xbox Remote Play: WebRTC (Google's libwebrtc, prebuilt), the stream Microsoft's own player uses
    implementation("io.getstream:stream-webrtc-android:1.3.10")
    // the TV app allows itself to draw over the HDMI input through the TV's own adb (SelfAdb), as Gamefa TV does
    "tvImplementation"("dev.mobile:dadb:2.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    // the TV app's screens drawn and walked with the remote's arrows (src/testTv): there is no TV or emulator here
    "testTvImplementation"("org.robolectric:robolectric:4.16")
}

// F246: the strong model is for phones: its library stays out of the TV's app
androidComponents {
    onVariants(selector().withFlavor("store" to "tv")) { it.packaging.jniLibs.excludes.addAll("**/liblitert*.so", "**/libLiteRt*.so") }
}
