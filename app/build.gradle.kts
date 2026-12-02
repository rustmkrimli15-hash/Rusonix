plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.rusonix.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.rusonix.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.8.0"
        val clientId = providers.gradleProperty("rusonix.googleClientId").orElse("").get()
        require(clientId.isEmpty() || clientId.matches(Regex("[0-9A-Za-z_-]+[.]apps[.]googleusercontent[.]com")))
        resValue("string", "google_web_client_id", clientId)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Release builds remain unsigned until a distributor supplies a stable signing key.
    val keystorePath = providers.environmentVariable("RUSONIX_KEYSTORE").orNull
    if (!keystorePath.isNullOrBlank()) {
        signingConfigs.create("publication") {
            storeFile = rootProject.projectDir.resolve(keystorePath).canonicalFile
            storePassword = providers.environmentVariable("RUSONIX_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("RUSONIX_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("RUSONIX_KEY_PASSWORD").get()
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("publication")
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(project(":library"))
    implementation(project(":playback"))
    implementation(project(":audio"))
    implementation(libs.coroutines)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.datastore.preferences)
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation("dev.chrisbanes.haze:haze:1.5.2")
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.compose.ui)
    androidTestImplementation(libs.android.junit)
    androidTestImplementation(libs.room.runtime)
    androidTestImplementation(libs.android.test.runner)
}
