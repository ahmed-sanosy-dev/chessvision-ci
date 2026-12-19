plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// BoardLab is a test-only app: it draws a chess board from a FEN with real open-source piece
// artwork, so the instrumented tests can point ChessVision at a board whose position is known.
android {
    namespace = "com.chessvision.boardlab"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.chessvision.boardlab"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        debug { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
