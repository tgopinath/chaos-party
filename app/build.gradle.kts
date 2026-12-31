plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

fun prop(name: String): String = (findProperty(name) as String?).orEmpty()

android {
    namespace = "com.chaosparty.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.chaosparty.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 2
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"${prop("chaos.privacyPolicyUrl").ifBlank { "https://example.com/chaos-party/privacy" }}\"")
        buildConfigField("String", "TERMS_URL", "\"${prop("chaos.termsUrl").ifBlank { "https://example.com/chaos-party/terms" }}\"")
        // Online rooms: Firebase project gopinath-apps over REST. A public web API key (same as the web apps'); no google-services.json.
        buildConfigField("String", "FIREBASE_API_KEY", "\"${prop("chaos.firebaseApiKey")}\"")
        buildConfigField("String", "STORE_URL", "\"https://play.google.com/store/apps/details?id=com.chaosparty.app\"")
    }

    signingConfigs {
        val store = prop("chaos.release.storeFile")
        if (store.isNotBlank()) create("release") {
            storeFile = file(store)
            storePassword = prop("chaos.release.storePassword")
            keyAlias = prop("chaos.release.keyAlias")
            keyPassword = prop("chaos.release.keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Room schema history for the migration unit test (Robolectric reads the debug variant's assets; release is unaffected).
    sourceSets.getByName("debug").assets.srcDir("$projectDir/schemas")
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }
    // The in-app language picker switches to any of the 12 languages at runtime, so every language ships in the base APK
    // (no per-language App Bundle splits that might not be installed).
    bundle { language { enableSplit = false } }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation("com.google.android.play:app-update:2.1.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.billing.ktx)

    // Online rooms: QR code for the room invite (encoder only, pure Java).
    implementation(libs.zxing.core)

    // Tilt Charades "Record this round": front camera + mic, word/timer overlay, MP4 (H.264/AAC).
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.effects)

    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
}
