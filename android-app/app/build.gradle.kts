plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.orion.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.orion.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // The repository's shared ORION CORE was previously outside every Gradle
    // source set. Compile it as part of the Android app until it is promoted
    // to a separately versioned Gradle module.
    sourceSets {
        getByName("main") {
            java.srcDir("../../orion-core/src/main/kotlin")
        }
        getByName("test") {
            java.srcDir("../../orion-core/src/test/kotlin")
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Bundled on-device models: OCR and image labels work without a first-run model download.
    implementation("com.google.mlkit:text-recognition:16.0.2")
    implementation("com.google.mlkit:image-labeling:17.0.9")
}
