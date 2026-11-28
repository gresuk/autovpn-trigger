plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "pw.x4.autovpn.trigger"
    compileSdk = 35

    defaultConfig {
        applicationId = "pw.x4.autovpn.trigger"
        minSdk = 26
        targetSdk = 35
        versionCode = 10101
        versionName = "1.1.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
