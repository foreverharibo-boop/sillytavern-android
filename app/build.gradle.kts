plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val parallelInstall = providers.gradleProperty("parallelInstall").orNull == "true"

android {
    namespace = "dev.silly.flight"
    compileSdk = 35
    defaultConfig {
        applicationId = if (parallelInstall) "dev.silly.flight.next" else "dev.silly.flight.prototype"
        manifestPlaceholders["appLabel"] = if (parallelInstall) "SillyTavern 새버전" else "SillyTavern"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "0.1.22-test"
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
