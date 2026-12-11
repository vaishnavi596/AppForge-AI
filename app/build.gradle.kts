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
        versionCode = 12
        versionName = "2.1.0"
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // 2.42.0: real JSON for the test bench (android.jar has only stubs)
}
