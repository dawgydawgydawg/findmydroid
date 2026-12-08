import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// release signing: ~/.config/findmyphone/signing.properties (never in git)
val signingProps = Properties().apply {
    val f = file(System.getProperty("user.home") + "/.config/findmyphone/signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.dawgydawgydawg.findmyphone"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "io.github.dawgydawgydawg.findmyphone"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            if (signingProps.isNotEmpty()) {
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
            // without a signing key the release APK is built unsigned (sign it yourself)
            signingConfig = if (signingProps.isNotEmpty()) signingConfigs.getByName("release") else null
        }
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
}
