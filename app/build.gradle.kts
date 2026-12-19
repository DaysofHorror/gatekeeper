plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "uk.co.bedroomcodestudios.gatekeeper"
    compileSdk = 34

    defaultConfig {
        applicationId = "uk.co.bedroomcodestudios.gatekeeper"
        minSdk = 29
        targetSdk = 34
        versionCode = 11
        versionName = "1.8.1"
        // GitHub Actions sets GITHUB_RUN_NUMBER, so the app shows the same build number as Releases.
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER") ?: "local"
        buildConfigField("String", "BUILD_NUMBER", "\"$buildNumber\"")
    }

    // A fixed signing key so each new build installs over the last one.
    signingConfigs {
        create("gatekeeper") {
            storeFile = file("gatekeeper.keystore")
            storePassword = "gatekeeper"
            keyAlias = "gatekeeper"
            keyPassword = "gatekeeper"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("gatekeeper")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("gatekeeper")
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
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Tells Gatekeeper when the phone is connected to Android Auto
    implementation("androidx.car.app:app:1.4.0")
}
