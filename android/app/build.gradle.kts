import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// release signing: ~/.config/findmydroid/signing.properties (never in git)
val signingProps = Properties().apply {
    val f = file(System.getProperty("user.home") + "/.config/findmydroid/signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.dawgydawgydawg.findmydroid"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "io.github.dawgydawgydawg.findmydroid"
        minSdk = 31
        targetSdk = 36
        versionCode = 11
        versionName = "1.6.0"
    }

    // F-Droid removes the signingConfigs block and the signingConfig line below and signs the APK itself
    signingConfigs {
        if (signingProps.isNotEmpty()) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // no signing key: the release APK is built unsigned
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work)
    // tests only; nothing of it ends up in the APK
    testImplementation(libs.junit)
}
