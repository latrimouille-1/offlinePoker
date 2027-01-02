plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "offlinepoker.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.latrimouille1.offlinepoker"
        minSdk = 24
        targetSdk = 34
        versionCode = 17
        versionName = "4.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core"))
}
