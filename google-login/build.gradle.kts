plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.rusonix.google"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.rusonix.google"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.8.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val key = providers.environmentVariable("RUSONIX_KEYSTORE").orNull
    if (!key.isNullOrBlank()) {
        signingConfigs.create("publication") {
            storeFile = rootProject.projectDir.resolve(key).canonicalFile
            storePassword = providers.environmentVariable("RUSONIX_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("RUSONIX_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("RUSONIX_KEY_PASSWORD").get()
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("publication")
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
}
