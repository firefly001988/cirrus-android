import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.cirrus.port"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.cirrus.port"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 26 // Android 8.0
        targetSdk = 34
        versionCode = 50
        versionName = "1.21.1"
        vectorDrawables.useSupportLibrary = true
    }

    // Actions signs the finished APK with apksigner outside the Gradle process.
    val unsignedRelease = providers.gradleProperty("cirrus.unsignedRelease").orNull == "true"
    val signingFile = rootProject.file("keystore.properties")
    if (!unsignedRelease && signingFile.isFile) {
        val local = Properties().apply { signingFile.reader(Charsets.UTF_8).use { load(it) } }
        fun required(name: String) = local.getProperty(name)?.takeIf { it.isNotBlank() }
            ?: error("Missing $name in keystore.properties")
        signingConfigs.create("localRelease") {
            storeFile = rootProject.file(required("storeFile"))
            storePassword = required("storePassword")
            keyAlias = required("keyAlias")
            keyPassword = required("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                unsignedRelease -> null
                signingFile.isFile -> signingConfigs.getByName("localRelease")
                else -> signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api"
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/INDEX.LIST"
        }
    }
}

dependencies {
    // Compose 1.7 exposes GraphicsLayer.record for in-app backdrop sampling.
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.emoji2:emoji2:1.3.0")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material")
    implementation("androidx.compose.animation:animation")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("io.coil-kt:coil-gif:2.6.0")
    // Already shipped by Coil 2.6. Use the same lifecycle-aware painter for decoded GIFs.
    implementation("com.google.accompanist:accompanist-drawablepainter:0.32.0")
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-session:1.3.1")
    implementation("androidx.media3:media3-common:1.3.1")
    // DefaultExtractorsFactory detects libFLAC automatically. Exclude the
    // forked player and session which duplicate AndroidX's classes.
    implementation("com.tidal.androidx.media3:media3-flac:1.5.0.1") { isTransitive = false }
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    // API 37 removed the InputManager.getInstance method used by Espresso 3.7 and earlier.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.8.0-alpha04")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
