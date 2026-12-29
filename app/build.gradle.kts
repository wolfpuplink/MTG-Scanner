plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.mtgscanner.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mtgscanner.app"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 5
        versionName = "2.1.$versionCode"
    }

    // Releases are signed with a private key that only GitHub Actions has (the SIGNING_KEY secret).
    val signingKeyFile = System.getenv("SIGNING_KEY_FILE")
    signingConfigs {
        if (signingKeyFile != null) create("release") {
            storeFile = file(signingKeyFile)
            storePassword = "android" // The secret is the key file itself.
            keyAlias = "release"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// The Android versions the tests need: 14 to run on (the sdk in the tests' @Config) and Robolectric's newest.
// Robolectric would download them itself, on every run and without retrying, so Gradle fetches them instead:
// Gradle's downloads are kept between runs on GitHub. Update these along with Robolectric.
val testAndroid = listOf("14-robolectric-10818077-i7", "15-robolectric-12650502-i7").map { version ->
    // One each, as a single configuration would keep only the newest.
    configurations.detachedConfiguration(dependencies.create("org.robolectric:android-all-instrumented:$version"))
        .apply { isTransitive = false }
}
val testAndroidFiles by tasks.registering(Sync::class) {
    from(testAndroid)
    into(layout.buildDirectory.dir("test-android"))
}
tasks.withType<Test>().configureEach {
    dependsOn(testAndroidFiles)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("test-android").get().asFile.path)
}

dependencies {
    // Compose
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Camera
    val cameraVersion = "1.4.1"
    implementation("androidx.camera:camera-camera2:$cameraVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraVersion")
    implementation("androidx.camera:camera-view:$cameraVersion")

    // On-device text recognition (bundled model, works offline)
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // QR codes, to show and to read
    implementation("com.google.zxing:core:3.5.3")

    // Networking + images
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.moshi:moshi:1.15.1") // streaming JSON for the price guide
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Being woken when there's news from friends
    implementation("com.google.firebase:firebase-messaging:24.1.0")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // Local database (scan history, collection, decks)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// A failure on GitHub can only be understood from its log.
tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
