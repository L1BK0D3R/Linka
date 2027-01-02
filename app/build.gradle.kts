import java.util.Base64
import java.util.zip.GZIPInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

// Signing credentials come from GitHub Actions Secrets (never committed):
// LINKA_KEYSTORE_BASE64 is decoded by the workflow to a temp file whose path
// is passed as LINKA_KEYSTORE_PATH; passwords/alias via env vars below.
val linkaKeystore: File = File(
    System.getenv("LINKA_KEYSTORE_PATH")
        ?: error("LINKA_KEYSTORE_PATH not set - signing secrets missing")
)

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
// Package the NDK's shared C++ runtime required by DJL's JNI tokenizer.
// Native libraries are copied into generated jniLibs for every supported ABI.
// ---------------------------------------------------------------------------
val ndkVersionForCppRuntime = "27.2.12479018"
val cppRuntimeJniLibsDir = layout.buildDirectory.dir("generated/jniLibs/cppRuntime")
val copyCppRuntime by tasks.registering(Copy::class) {
    val sdkDir = (System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME"))
        ?.let(::File) ?: error("ANDROID_SDK_ROOT or ANDROID_HOME must be set to package libc++_shared.so")
    val hostTag = when {
        System.getProperty("os.name").lowercase().contains("mac") -> "darwin-x86_64"
        System.getProperty("os.name").lowercase().contains("windows") -> "windows-x86_64"
        else -> "linux-x86_64"
    }
    val ndkSysrootLibs = sdkDir.resolve("ndk/$ndkVersionForCppRuntime/toolchains/llvm/prebuilt/$hostTag/sysroot/usr/lib")
    // arm64-v8a only (v2.20): x86_64 was for emulators and roughly
    // doubled the native payload on real phones. Emulator testing
    // needs an arm64 system image now.
    from(ndkSysrootLibs.resolve("aarch64-linux-android/libc++_shared.so")) { into("arm64-v8a") }
    into(cppRuntimeJniLibsDir)
}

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
    ndkVersion = ndkVersionForCppRuntime

    defaultConfig {
        applicationId = "com.han.linka"
        minSdk = 26
        targetSdk = 34
        // CI builds get a versionCode from the Actions run number so every
        // published APK is newer than the last and installs as an update.
        // Local builds fall back to a fixed code above the old releases.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 4) + 100
        versionName = "2.64"
        // ONNX Runtime and DJL tokenizer native binaries: arm64-v8a
        // only (v2.20) — every real phone Han targets is arm64;
        // x86_64 emulator images will not install this APK.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("linka") {
            storeFile = linkaKeystore
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: error("KEYSTORE_PASSWORD not set")
            keyAlias = System.getenv("KEY_ALIAS") ?: error("KEY_ALIAS not set")
            keyPassword = System.getenv("KEY_PASSWORD") ?: error("KEY_PASSWORD not set")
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
            jniLibs.srcDir(cppRuntimeJniLibsDir)
        }
    }

    packaging {
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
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
    // Keep DJL Java tokenizer and its Android JNI binary on the same release.
    implementation("ai.djl.huggingface:tokenizers:0.33.0")
    implementation("ai.djl.android:tokenizer-native:0.33.0")
    // Inline autofill chip styles (UiVersions) so password managers
    // like Bitwarden render their suggestions in the keyboard strip.
    implementation("androidx.autofill:autofill:1.1.0")
    // FCM instant update push (v2.57): topic linka_updates,
    // data-only message triggers the normal update check.
    implementation("com.google.firebase:firebase-messaging:23.4.1")
}

// Ensure the shared C++ runtime is present before Android packages native libraries.
tasks.named("preBuild").configure { dependsOn(copyCppRuntime) }
