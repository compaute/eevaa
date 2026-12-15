import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Voix neuronale hors ligne : sherpa-onnx (Apache-2.0) n'est publié qu'en AAR sur GitHub (pas sur
// Maven Central). Il est téléchargé une fois dans build/ et vérifié par son empreinte SHA-256 avant
// d'être utilisé : un fichier modifié ou corrompu arrête le build.
val sherpaVersion = "1.13.8"
val sherpaSha256 = "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96"
val sherpaAar: File = layout.buildDirectory.file("tiers/sherpa-onnx-$sherpaVersion.aar").get().asFile

fun sha256(f: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    f.inputStream().use { stream ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().joinToString("") { b -> String.format("%02x", b) }
}

if (!sherpaAar.exists() || sha256(sherpaAar) != sherpaSha256) {
    sherpaAar.parentFile.mkdirs()
    val part = File(sherpaAar.path + ".part")
    URI("https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar")
        .toURL().openStream().use { stream -> part.outputStream().use { out -> stream.copyTo(out) } }
    check(sha256(part) == sherpaSha256) { "sherpa-onnx $sherpaVersion : empreinte SHA-256 inattendue, build arrêté." }
    sherpaAar.delete()
    check(part.renameTo(sherpaAar)) { "sherpa-onnx : impossible de placer l'AAR dans build/." }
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
        // Bibliothèques natives (Vosk, sherpa-onnx) : téléphones ARM 64 et 32 bits seulement.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    packaging {
        // Bibliothèques natives compressées dans l'APK : mise à jour à télécharger bien plus légère.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += setOf(
                "META-INF/versions/**/module-info.class",
                "META-INF/versions/**/OSGI-INF/MANIFEST.MF",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
            )
        }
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
    // Écoute hors ligne du mot « Bulle » et des questions (Vosk, Apache-2.0) : micro ouvert en continu,
    // sans les coupures ni les bips de la reconnaissance vocale d'Android.
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    // Voix neuronale gratuite sur le téléphone (sherpa-onnx + modèle Supertonic, téléchargé à part).
    implementation(files(sherpaAar))
    // Décompression du modèle de voix (.tar.bz2).
    implementation("org.apache.commons:commons-compress:1.27.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

tasks.withType<Test>().configureEach {
    testLogging { showStandardStreams = true }
}
