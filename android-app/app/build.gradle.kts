import java.net.URL
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val generatedVoskAssets = layout.buildDirectory.dir("generated/voskAssets")
val voskModels = listOf(
    Triple("fr", "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip", "vosk-model-small-fr-0.22"),
    Triple("en", "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", "vosk-model-small-en-us-0.15")
)

val prepareVoskModels by tasks.registering {
    outputs.dir(generatedVoskAssets)
    doLast {
        val root = generatedVoskAssets.get().asFile
        root.mkdirs()
        voskModels.forEach { (language, source, expectedFolder) ->
            val target = root.resolve("model-$language")
            if (target.resolve("conf/model.conf").exists()) return@forEach
            target.deleteRecursively()
            val zip = layout.buildDirectory.file("downloads/$expectedFolder.zip").get().asFile
            zip.parentFile.mkdirs()
            if (!zip.exists() || zip.length() < 1_000_000L) {
                logger.lifecycle("Téléchargement du modèle Vosk $language pour la reconnaissance hors ligne…")
                val connection = URL(source).openConnection().apply {
                    connectTimeout = 20000
                    readTimeout = 120000
                }
                connection.getInputStream().use { input -> zip.outputStream().use { output -> input.copyTo(output) } }
                require(zip.length() > 1_000_000L) { "Téléchargement incomplet du modèle Vosk $language" }
            }
            val staging = root.resolve("extract-$language")
            staging.deleteRecursively()
            staging.mkdirs()
            ZipInputStream(zip.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val out = staging.resolve(entry.name).canonicalFile
                    require(out.toPath().startsWith(staging.canonicalFile.toPath())) { "Entrée ZIP invalide" }
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile.mkdirs()
                        out.outputStream().use { zis.copyTo(it) }
                    }
                    zis.closeEntry()
                }
            }
            val unpacked = staging.resolve(expectedFolder)
            require(unpacked.isDirectory && unpacked.resolve("conf/model.conf").isFile) {
                "Modèle Vosk $language incomplet ou structure inattendue"
            }
            unpacked.copyRecursively(target, overwrite = true)
            staging.deleteRecursively()
        }
    }
}

android {
    namespace = "com.orion.assistant"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.orion.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 31
        versionName = "3.1.0"
        ndkVersion = "27.0.12077973"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        externalNativeBuild { cmake { cppFlags += listOf("-std=c++17", "-O2") } }
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug { applicationIdSuffix = ".debug" }
    }
    sourceSets["main"].assets.srcDir(generatedVoskAssets)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    }
    packaging { jniLibs { useLegacyPackaging = true } }
}

tasks.named("preBuild").configure { dependsOn(prepareVoskModels) }

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.android.gms:play-services-tasks:18.2.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    testImplementation("junit:junit:4.13.2")
}
