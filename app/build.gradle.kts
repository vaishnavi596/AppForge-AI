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
        versionCode = 13
        versionName = "2.2.0"
        ndk { abiFilters += "arm64-v8a" }   // shell 2.2.0: the phone AI engine ships only for 64-bit ARM phones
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
}

dependencies {
    implementation("com.google.ai.edge.litertlm:litertlm-android:latest.release")   // shell 2.2.0: on-device LLM engine (Gemma .litertlm files)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // 2.42.0: real JSON for the test bench (android.jar has only stubs)
}
