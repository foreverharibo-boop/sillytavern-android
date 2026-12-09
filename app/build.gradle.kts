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
        manifestPlaceholders["appLabel"] = "SillyTavern"
        minSdk = 26
        targetSdk = 35
        versionCode = 45
        versionName = "0.1.44-test"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Release APKs are signed outside Gradle; private signing keys are never committed.
    buildTypes { release { isMinifyEnabled = false; isDebuggable = false } }
    lint { abortOnError = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

