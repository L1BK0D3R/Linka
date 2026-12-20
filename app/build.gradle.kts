import java.util.Base64
import java.util.zip.GZIPInputStream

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

// ---------------------------------------------------------------------------
// Bundled emoji font: Noto Color Emoji 2.055 (Unicode 18.0, COLRv1,
// SIL OFL 1.1 — license in app/src/main/assets/fonts/OFL.txt), so the
// newest emoji render in the panel even when the phone's system emoji
// font is older. The Google Fonts build also carries a 20 MB SVG table
// Android cannot use; that table is stripped, leaving the 5.1 MB COLRv1
// font. It is committed gzipped+base64 (fonts/NotoColorEmoji.ttf.gz.b64,
// ~3.9 MB text) because this repo is pushed as text, and decoded here
// into a generated assets dir at build time. In the APK it compresses
// to ~2.9 MB. COLRv1 rendering needs Android 13+; older versions fall
// back to the system emoji font (see LinkaKeyboardService.emojiTypeface).
// ---------------------------------------------------------------------------
val emojiAssetsDir: File = layout.buildDirectory.dir("generated/emojiAssets").get().asFile.apply {
    val fontFile = File(this, "fonts/NotoColorEmoji.ttf")
    fontFile.parentFile.mkdirs()
    val encoded = rootProject.file("fonts/NotoColorEmoji.ttf.gz.b64")
        .readText().replace(Regex("\\s"), "")
    val gz = Base64.getDecoder().decode(encoded)
    GZIPInputStream(gz.inputStream()).use { input ->
        fontFile.outputStream().use { output -> input.copyTo(output) }
    }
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
        versionName = "1.96"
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

    sourceSets {
        named("main") {
            assets.srcDir(emojiAssetsDir)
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
    // Inline autofill chip styles (UiVersions) so password managers
    // like Bitwarden render their suggestions in the keyboard strip.
    implementation("androidx.autofill:autofill:1.1.0")
}
