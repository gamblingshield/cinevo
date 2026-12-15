plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.cinevo.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "fr.cinevo.tv"
        minSdk = 23
        targetSdk = 34
        versionCode = 29
        versionName = "1.10.17"

        buildConfigField("String", "SUPABASE_URL", "\"https://ubsvtzoitmlwdxtxenvn.supabase.co\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"sb_publishable_3FYWB64qv_PIRBcBWusr7g_YOk1Pr2A\"")
    }

    signingConfigs {
        getByName("debug") {
            val ks = file("cinevo-signing.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "cinevo2026tv"
                keyAlias = "cinevotv"
                keyPassword = "cinevo2026tv"
            }
        }
        create("release") {
            storeFile = file("cinevo-signing.jks")
            storePassword = "cinevo2026tv"
            keyAlias = "cinevotv"
            keyPassword = "cinevo2026tv"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("release")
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
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    // Jetpack Compose for Android TV (D-Pad navigation & Leanback)
    implementation("androidx.tv:tv-foundation:1.0.0-alpha11")
    implementation("androidx.tv:tv-material:1.0.0-rc01")

    // Media3 ExoPlayer (4K / HDR / Dolby Vision / HLS .m3u8 / MP4)
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-ui:1.3.1")

    // Images, Realtime WebSocket & Coroutines
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
