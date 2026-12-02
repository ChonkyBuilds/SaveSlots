import java.util.Properties

/**
 * The app version: `-PappVersion=MAJOR.MINOR[.PATCH]` (the release workflow passes the tag without
 * its "v"), else 1.0 for local builds. The version code is derived from it (1.2 → 1002000,
 * 1.2.3 → 1002003), so every later release is an upgrade Android accepts.
 */
val appVersionName: String = (findProperty("appVersion") as String?)?.takeIf { it.isNotBlank() } ?: "1.0"
val appVersionCode: Int = run {
    val parts = appVersionName.split('.')
    require(parts.size in 2..3 && parts.all { p -> p.toIntOrNull()?.let { it in 0..999 } == true }) {
        "appVersion must be MAJOR.MINOR or MAJOR.MINOR.PATCH (each 0-999), got '$appVersionName'"
    }
    val (major, minor, patch) = parts.map(String::toInt) + List(3 - parts.size) { 0 }
    require(major in 0..2000) { "major version too large" }
    major * 1_000_000 + minor * 1_000 + patch
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.saveslots"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.saveslots"
        minSdk = 30
        targetSdk = 35
        // Release builds get the version from the git tag (CI: -PappVersion=1.2 for tag v1.2).
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // Release signing: the key and its passwords live outside the repo. Locally in
    // ~/.saveslots-signing/keystore.properties (storeFile, storePassword, keyAlias, keyPassword);
    // in CI (GitHub Actions) in the environment variables SAVESLOTS_KEYSTORE (path to the .jks),
    // SAVESLOTS_STORE_PASSWORD, SAVESLOTS_KEY_ALIAS and SAVESLOTS_KEY_PASSWORD.
    // Without either the release build is unsigned (and can't be installed).
    val signingProps = File(System.getProperty("user.home"), ".saveslots-signing/keystore.properties")
        .takeIf { it.isFile }
        ?.let { f -> Properties().apply { f.inputStream().use(::load) } }
        ?: System.getenv("SAVESLOTS_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { path ->
            Properties().apply {
                setProperty("storeFile", path)
                setProperty("storePassword", System.getenv("SAVESLOTS_STORE_PASSWORD") ?: "")
                setProperty("keyAlias", System.getenv("SAVESLOTS_KEY_ALIAS") ?: "")
                setProperty("keyPassword", System.getenv("SAVESLOTS_KEY_PASSWORD") ?: "")
            }
        }
    signingConfigs {
        if (signingProps != null) create("release") {
            storeFile = file(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.appcompat)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
}
