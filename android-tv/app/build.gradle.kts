plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val cinevoStorePath = System.getenv("CINEVO_KEYSTORE_PATH")
val cinevoStorePassword = System.getenv("CINEVO_KEYSTORE_PASSWORD")
val cinevoKeyAlias = System.getenv("CINEVO_KEY_ALIAS")
val cinevoKeyPassword = System.getenv("CINEVO_KEY_PASSWORD")
val hasReleaseSigning = listOf(cinevoStorePath, cinevoStorePassword, cinevoKeyAlias, cinevoKeyPassword).all { !it.isNullOrBlank() }

android {
    namespace = "fr.cinevo.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "fr.cinevo.tv"
        minSdk = 23
        targetSdk = 34
        versionCode = 30
        versionName = "1.10.18"

        buildConfigField("String", "SUPABASE_URL", "\"https://ubsvtzoitmlwdxtxenvn.supabase.co\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"sb_publishable_3FYWB64qv_PIRBcBWusr7g_YOk1Pr2A\"")
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(cinevoStorePath!!)
                storePassword = cinevoStorePassword
                keyAlias = cinevoKeyAlias
                keyPassword = cinevoKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    implementation("androidx.tv:tv-foundation:1.0.0-alpha11")
    implementation("androidx.tv:tv-material:1.0.0-rc01")
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-ui:1.3.1")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
