import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---------------------------------------------------------------------------
// Consistent signing key (personal use only — NOT for Play Store).
//
// Every GitHub Actions runner used to generate its own random debug key, so
// each new APK had a different signature and Android refused to install it
// over the old one ("uninstall first"). To fix that, all builds (debug and
// release) now sign with one dedicated keystore committed to this repo as
// base64 text (signing/linka.keystore.b64), decoded here at build time.
// The password is intentionally in plain sight below: this key only proves
// "same app as before" for personal sideloading. Never use it for a public
// Play Store release — generate a private key and keep it out of git then.
// ---------------------------------------------------------------------------
val linkaKeystore: File = layout.buildDirectory.file("linka.keystore").get().asFile.apply {
    parentFile.mkdirs()
    val encoded = rootProject.file("signing/linka.keystore.b64")
        .readText().replace(Regex("\\s"), "")
    writeBytes(Base64.getDecoder().decode(encoded))
}

android {
    namespace = "com.han.linka"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.han.linka"
        minSdk = 26
        targetSdk = 34
        // CI builds get a versionCode from the Actions run number so every
        // published APK is newer than the last and installs as an update.
        // Local builds fall back to a fixed code above the old releases.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 4) + 100
        versionName = "1.17"
        // ONNX Runtime ships large native libs; keep the two ABIs that
        // cover Han's phone and emulators so the APK stays reasonable.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("linka") {
            storeFile = linkaKeystore
            storePassword = "***REMOVED***"
            keyAlias = "linka"
            keyPassword = "***REMOVED***"
            storeType = "PKCS12"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("linka")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("linka")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // IME UI is framework-only classic Views (no AndroidX/Compose).
    // ONNX Runtime runs the offline Myanmar voice model (downloaded
    // separately, see OfflineVoice.kt / MBoard MIT credit in README).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.2")
}
