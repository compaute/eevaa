import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numéro de build = numéro d'exécution du workflow GitHub (v1.0.N).
// Il doit toujours augmenter pour que la mise à jour automatique fonctionne.
val buildNumber = (System.getenv("BUILD_NUMBER") ?: "1").toInt()

android {
    namespace = "fr.doubledammit.bulle"
    compileSdk = 35

    defaultConfig {
        // Même identifiant que l'ancienne version Flutter : la mise à jour s'installe par-dessus.
        applicationId = "fr.doubledammit.bulle_de_pixel"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    signingConfigs {
        // Clé fixe partagée par tous les builds (sinon Android refuse la mise à jour).
        create("bulle") {
            storeFile = rootProject.file("signing/bulle.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storeType = "pkcs12"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("bulle")
        }
        debug {
            signingConfig = signingConfigs.getByName("bulle")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Sonde temporaire (retirée avant fusion) : Vosk JVM pour mesurer la détection de « Bulle ».
    testImplementation("com.alphacephei:vosk:0.3.45")
}

tasks.withType<Test>().configureEach {
    testLogging { showStandardStreams = true }
}
