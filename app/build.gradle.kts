plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Two builds from the same code, so both can sit on one phone and you can tell them apart:
//   gradle assembleRelease                → "Telecel Relay" (redbundle.top), app ID com.mavetech.telecelrelay
//   gradle -Pmaptel=true assembleRelease  → "Maptel Relay"  (maptel.top),   app ID com.mavetech.telecelrelay.maptel
val maptel = (project.findProperty("maptel") as String?) == "true"

android {
    namespace = "com.mavetech.telecelrelay"
    compileSdk = 36

    defaultConfig {
        // Same application ID and signing key as 1.x, so this installs over the old app and keeps its pairing.
        applicationId = "com.mavetech.telecelrelay"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = if (maptel) "2.0.0-maptel" else "2.0.0"
        if (maptel) applicationIdSuffix = ".maptel"
        resValue("string", "app_name", if (maptel) "Maptel Relay" else "Telecel Relay")
        // QR code login link this build opens from other scanners (its own scanner accepts both).
        manifestPlaceholders["pairScheme"] = if (maptel) "maptelrelay" else "telecelrelay"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("relay") {
            // CI can supply the key through secrets; otherwise the key kept in this private repo is used.
            val ksPath = System.getenv("RELAY_KEYSTORE_PATH")
            storeFile = if (ksPath.isNullOrBlank()) file("../relay.keystore") else file(ksPath)
            storePassword = System.getenv("RELAY_KEYSTORE_PASSWORD") ?: "telecelrelay"
            keyAlias = System.getenv("RELAY_KEY_ALIAS") ?: "relay"
            keyPassword = System.getenv("RELAY_KEY_PASSWORD") ?: "telecelrelay"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("relay")
        }
        debug {
            signingConfig = signingConfigs.getByName("relay")
        }
    }

    buildFeatures {
        buildConfig = true
        viewBinding = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = true
        warningsAsErrors = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.webkit:webkit:1.11.0")
    // Google's QR scanner: runs in Google Play services, so the app needs no camera permission.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-contrib:3.6.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
