plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "tv.keni.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "tv.keni.launcher"
        minSdk = 28
        targetSdk = 34
        versionCode = 21
        versionName = "0.9.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file(System.getenv("KENI_STORE_FILE") ?: rootProject.file("keni-debug.keystore").path)
            storePassword = System.getenv("KENI_STORE_PASSWORD") ?: "keni123"
            keyAlias = System.getenv("KENI_KEY_ALIAS") ?: "keni"
            keyPassword = System.getenv("KENI_KEY_PASSWORD") ?: "keni123"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
}
