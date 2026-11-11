plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.cedric.pointscolis"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.cedric.pointscolis"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.10"
    }

    // Clé de signature FIXE : les mises à jour s'installent par-dessus sans désinstaller.
    // Garde une copie de pointscolis.jks en lieu sûr.
    signingConfigs {
        create("fixe") {
            storeFile = file("pointscolis.jks")
            storePassword = "***RETIRE***"
            keyAlias = "pointscolis"
            keyPassword = "***RETIRE***"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixe")
        }
        debug {
            signingConfig = signingConfigs.getByName("fixe")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
}
