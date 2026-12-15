import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signing release dibaca dari keystore.properties di root repo bila ada.
// Di CI file itu ditulis dari GitHub Secrets (KEYSTORE_*); lokal dari file
// yang sama (di-ignore git). Tanpa file itu release tidak ter-sign.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.yttube"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yttube"
        minSdk = 26
        targetSdk = 35
        versionCode = 220
        versionName = "0.2.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Kunci Innertube publik (AIza...) tidak di-commit ke repo publik.
        // Diisi CI dari GitHub Secrets: -PytApiKey=... atau env YT_API_KEY.
        val apiKey = (project.findProperty("ytApiKey") as String?)
            ?: System.getenv("YT_API_KEY")
            ?: ""
        buildConfigField("String", "YT_API_KEY", "\"$apiKey\"")
        // Kredensial OAuth TV (device-code) — juga hanya dari Secrets/env,
        // tidak pernah di-commit ke repo publik.
        val oauthId = (project.findProperty("ytOauthClientId") as String?)
            ?: System.getenv("YT_OAUTH_CLIENT_ID") ?: ""
        val oauthSecret = (project.findProperty("ytOauthClientSecret") as String?)
            ?: System.getenv("YT_OAUTH_CLIENT_SECRET") ?: ""
        buildConfigField("String", "YT_OAUTH_CLIENT_ID", "\"$oauthId\"")
        buildConfigField("String", "YT_OAUTH_CLIENT_SECRET", "\"$oauthSecret\"")
    }

    signingConfigs {
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    // Media3 memakai API @UnstableApi; lint tidak boleh menggagalkan build rilis.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86")
            isUniversalApk = true
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    // Player + background media session (notifikasi, lockscreen, headset).
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
