import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystoreProperties = Properties()
val keystorePropertiesPath = System.getenv("QINGPING_KEYSTORE_PROPERTIES")
    ?: rootProject.file("keystore.properties").absolutePath
val keystorePropertiesFile = file(keystorePropertiesPath)
val hasPropertiesSigning = keystorePropertiesFile.isFile
if (hasPropertiesSigning) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}

val envKeystoreFile = System.getenv("QINGPING_KEYSTORE_FILE")
val envStorePassword = System.getenv("QINGPING_KEYSTORE_PASSWORD")
val envKeyAlias = System.getenv("QINGPING_KEY_ALIAS")
val envKeyPassword = System.getenv("QINGPING_KEY_PASSWORD")
val envSigningValues = listOf(envKeystoreFile, envStorePassword, envKeyAlias, envKeyPassword)
val hasEnvSigning = envSigningValues.all { !it.isNullOrBlank() }
if (envSigningValues.any { !it.isNullOrBlank() } && !hasEnvSigning) {
    error("Set all four of QINGPING_KEYSTORE_FILE, QINGPING_KEYSTORE_PASSWORD, QINGPING_KEY_ALIAS and QINGPING_KEY_PASSWORD, or none of them.")
}
val hasReleaseKeystore = hasEnvSigning || hasPropertiesSigning

android {
    namespace = "com.qingping.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.qingping.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.1.1"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                // Environment variables take precedence over keystore.properties.
                storeFile = file(envKeystoreFile ?: keystoreProperties.getProperty("storeFile"))
                storePassword = envStorePassword ?: keystoreProperties.getProperty("storePassword")
                keyAlias = envKeyAlias ?: keystoreProperties.getProperty("keyAlias")
                keyPassword = envKeyPassword ?: keystoreProperties.getProperty("keyPassword")
                storeType = if (hasEnvSigning) "PKCS12" else keystoreProperties.getProperty("storeType", "PKCS12")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Signed when keystore.properties (or QINGPING_KEYSTORE_PROPERTIES) is supplied.
            // Without it Gradle emits app-release-unsigned.apk for local inspection.
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
