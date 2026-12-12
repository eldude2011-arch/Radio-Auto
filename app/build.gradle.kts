plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ro.radio.auto"
    compileSdk = 34

    defaultConfig {
        applicationId = "ro.radio.auto"
        minSdk = 26          // Android 8+
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }
    // Aceeași cheie la fiecare compilare, ca versiunile noi să se instaleze peste cele vechi.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // numele fișierului arată versiunea, ex. RadioAuto-v1.0.apk
    applicationVariants.all {
        val variant = this
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "RadioAuto-v${variant.versionName}.apk"
        }
    }
}

dependencies {
    // Media3: redarea stream-urilor + sesiunea media pe care o folosește Android Auto
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    // HLS (.m3u8): unele posturi, ca Smart FM, transmit în bucăți scurte, nu ca stream continuu
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
}
