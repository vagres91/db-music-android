plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Every GitHub Actions build gets a higher number, so the app can tell when a newer one is out.
val build = (System.getenv("DB_BUILD") ?: "1").toInt()
val base = rootProject.file("version.txt").readText().trim()

android {
    namespace = "com.alchemia.dbmusic"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alchemia.dbmusic"
        minSdk = 26
        targetSdk = 35
        versionCode = build
        versionName = "$base ($build)"
        buildConfigField("String", "BASE_VERSION", "\"$base\"")
        buildConfigField("int", "BUILD", "$build")
    }

    signingConfigs {
        create("release") {
            // The same key for every build: otherwise Android refuses to install the update.
            storeFile = rootProject.file("signing/dbmusic.jks")
            storePassword = "dbmusic"
            keyAlias = "dbmusic"
            keyPassword = "dbmusic"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.guava:guava:33.3.1-android")
}
