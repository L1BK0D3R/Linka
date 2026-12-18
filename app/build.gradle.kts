plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.han.linka"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.han.linka"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    // Intentionally framework-only (no AndroidX/Compose): the IME UI is built
    // with classic Views, which is the most reliable approach inside an
    // InputMethodService and keeps the APK tiny. Kotlin stdlib is added by
    // the Kotlin plugin automatically.
}
