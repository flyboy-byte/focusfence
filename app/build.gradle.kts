plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The Android runtime the gallery screenshot test runs on (@Config sdk 34), for Robolectric's offline mode.
val robolectricAndroid: Configuration by configurations.creating
val robolectricDir = layout.buildDirectory.dir("robolectric-deps")
val robolectricRuntime = tasks.register<Sync>("robolectricRuntime") {
    from(robolectricAndroid)
    into(robolectricDir)
}

android {
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Compare screenshots by default; -Proborazzi.record writes new ones.
                it.systemProperty(if (project.hasProperty("roborazzi.record")) "roborazzi.test.record" else "roborazzi.test.verify", "true")
                // Robolectric fetched its Android runtime itself during the test, and that download failed often on CI
                // (2026-12-10 and 2026-12-13). Gradle fetches it instead (cached, with retries) and Robolectric runs offline.
                it.dependsOn(robolectricRuntime)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.absolutePath)
            }
        }
    }
    namespace = "app.focusfence"
    compileSdk = 36

    // Plan 15: the warnings triaged on 2026-11-26 (kept on purpose, or waiting for targetSdk 35) live in the baseline,
    // so lint's report shows only new ones. Regenerate with ./gradlew updateLintBaseline after fixing one.
    lint {
        baseline = file("lint-baseline.xml")
        // Style only: "use the KTX helper" on a hundred prefs edits. Not worth the churn.
        disable += "UseKtx"
    }

    defaultConfig {
        // Separate app id from the original Focus Fence so this
        // accountability build installs alongside it, not over it.
        applicationId = "com.flyboybyte.focusfence"
        minSdk = 26
        targetSdk = 35
        versionCode = 84
        versionName = "4.8.1-accountable"
        // Plan 21, R17: lifecycle tests on a real Android (CI's emulator job, `connectedDebugAndroidTest`).
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing is driven by environment variables so the keystore and
    // passwords live only in CI secrets, never in the repo. Without them
    // (e.g. local debug builds) the release config is simply unsigned.
    signingConfigs {
        create("release") {
            val ksFile = System.getenv("KEYSTORE_FILE")
            if (ksFile != null) {
                storeFile = file(ksFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    // The build tools would otherwise put a dependency list in the signed APK that only Google can read. F-Droid refuses
    // it and nobody else can check it (tools/check_apk.py).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildTypes {
        release {
            // Minification is off for the first signed release so obfuscation
            // can't break reflection/native paths (TFLite); re-enable with
            // proguard rules once verified on a device.
            isMinifyEnabled = false
            // The commit id AGP writes into the APK would differ between a build from the tag and F-Droid's build of
            // the same source, so F-Droid's byte comparison against our signed copy would fail.
            vcsInfo.include = false
            // Phones only: the x86 libraries are 12 MB that only emulators use. Debug builds keep them (CI's emulator job).
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (System.getenv("KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // The bundled classifier is copied out via AssetManager.openFd, which only works
    // for stored (uncompressed) assets. A .tflite barely compresses anyway.
    androidResources {
        noCompress += "tflite"
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.activity:activity-ktx:1.12.4")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("com.google.android.material:material:1.14.0")
    // Background sync to the accountability server. These lines need compileSdk 36 (targetSdk stays 35 until the
    // behaviour changes are checked on a phone). Newer ones need AGP 9, a later step.
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    // Plan 13: the invite's QR code, drawn on the phone (pure Java, Apache-2.0; encoding only, no camera).
    implementation("com.google.zxing:core:3.5.3")

    // On-device screenshot classifier (optional at runtime: capture works with
    // no model present, it just produces score-less shots). Model is supplied
    // by the owner into filesDir, never bundled.
    implementation("com.google.ai.edge.litert:litert:1.4.2")

    testImplementation("junit:junit:4.13.2")
    // Screenshot test of the component gallery (JVM, no phone).
    testImplementation("org.robolectric:robolectric:4.15.1")
    robolectricAndroid("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7") { isTransitive = false }
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.46.1")
    testImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
}
