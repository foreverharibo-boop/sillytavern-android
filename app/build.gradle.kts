plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.silly.flight"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.silly.flight.prototype"
        minSdk = 26
        targetSdk = 35
        versionCode = 22
        versionName = "0.1.21-test"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Use the local Android SDK debug key; private signing keys are never committed.
    buildTypes { release { isMinifyEnabled = false } }
    lint { abortOnError = true }
}
dependencies { testImplementation("junit:junit:4.13.2") }
