plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.orion.assistant"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.orion.assistant"
        minSdk = 26
        targetSdk = 34
        versionCode = 40
        versionName = "1.13.2"
    }
}
