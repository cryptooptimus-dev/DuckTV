import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun cfg(k: String): String = (localProps.getProperty(k) ?: System.getenv(k) ?: "").replace("\"", "")

android {
    namespace = "com.pengutv"
    compileSdk = 34
    defaultConfig {
        applicationId = if (project.hasProperty("tvPreview")) "com.ducktv.app.preview" else "com.ducktv.app"
        minSdk = 21
        targetSdk = 34
        // CI passes VERSION_CODE (the run number) so every build is newer than the last and installs over it
        val vc = System.getenv("VERSION_CODE")?.toIntOrNull()
        versionCode = vc ?: 3
        versionName = if (vc != null) "1.3.$vc" else "1.3"
        // TV boxes are ARM; dropping x86 keeps the APK smaller now that VLC native libs are bundled
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        // Optional build-time defaults (typing on a TV remote is painful). Leave empty to enter in-app.
        buildConfigField("String", "DEFAULT_ADDON_URL", "\"${cfg("ADDON_URL")}\"")
        buildConfigField("String", "DEFAULT_TMDB_KEY", "\"${cfg("TMDB_API_KEY")}\"")
        // Optional extra addon manifest URLs to preload (space/comma/newline separated)
        buildConfigField("String", "DEFAULT_EXTRA_ADDONS", "\"${cfg("EXTRA_ADDON_URLS").replace("\n", " ")}\"")
        // In-app updates: version.json of the newest release, and the Buy me a coffee page (both overridable at build time)
        buildConfigField("String", "UPDATE_URL", "\"${cfg("UPDATE_URL").ifBlank { "https://github.com/taurus777/DuckTV-releases/releases/latest/download/version.json" }}\"")
        buildConfigField("String", "COFFEE_URL", "\"${cfg("COFFEE_URL").ifBlank { "https://buymeacoffee.com" }}\"")
    }
    // One fixed signing key for every build, so a new APK installs OVER the old one (no uninstall, data kept)
    signingConfigs { getByName("debug") { storeFile = file("debug.keystore"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" } }
    testOptions.unitTests.isIncludeAndroidResources = true
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.6.8")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.6.8")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    // Second playback engine (plays what ExoPlayer cannot: odd containers, DTS/AC3 audio, extension-less links)
    implementation("org.videolan.android:libvlc-all:3.6.5")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
