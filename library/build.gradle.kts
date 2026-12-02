plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}
android {
    namespace = "dev.rusonix.library"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.1")
    implementation(libs.coroutines)
    implementation(libs.room.runtime)
    implementation(libs.mp3agic)
    implementation("io.github.kyant0:taglib:1.0.5")
    ksp(libs.room.compiler)
}
