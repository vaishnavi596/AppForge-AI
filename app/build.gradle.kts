plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.appforge.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.appforge.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "2.3.0"
        ndk {
            abiFilters += "arm64-v8a"   // shell 2.2.0: the phone AI engine ships only for 64-bit ARM phones
            if (project.hasProperty("test_x86")) abiFilters += "x86_64"   // shell 2.3.0: emulator check of the engine start only (CI), never in a released APK
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // shell v2: one fixed signing key (kept as a GitHub Actions secret, never in the repo), so a new APK installs over the old one.
    // Without the secret (a local build, a fork) the normal debug key is used.
    val ks = System.getenv("APPFORGE_KEYSTORE")
    signingConfigs {
        create("fixed") {
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("APPFORGE_KS_PASS")
                keyAlias = "appforge"
                keyPassword = System.getenv("APPFORGE_KS_PASS")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (ks != null && file(ks).exists()) signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // shell 2.2.0: the phone-AI adapter is kept apart from the OTA core, which reaches it by name only
    sourceSets["main"].java.srcDir("src/main/llm")

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // shell 2.3.0: llama.cpp's server ships as lib/arm64-v8a/libllama_server.so (built by CI, not kept in git) and must be
    // unpacked on install, because Android runs an app's own program only from its library folder
    packaging {
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    implementation("com.google.mediapipe:tasks-genai:0.10.24")   // shell 2.2.0: on-device LLM engine (MediaPipe, .task model files)
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.json:json:20240303")   // 2.42.0: real JSON for the test bench (android.jar has only stubs)
}
