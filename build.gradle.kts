// Top-level build file. Versions are a known-good combination:
// AGP 8.5.2 + Kotlin 2.0.20 + Gradle 8.7 + JDK 17.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    // FCM instant update push (v2.57): reads app/google-services.json
    id("com.google.gms.google-services") version "4.4.2" apply false
}
