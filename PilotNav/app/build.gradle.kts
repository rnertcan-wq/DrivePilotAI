import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { input -> load(input) }
}
fun setting(name: String, fallback: String): String =
    providers.gradleProperty(name).orNull
        ?: providers.environmentVariable(name).orNull
        ?: localProperties.getProperty(name)
        ?: fallback

val routingBaseUrl = setting("PILOTNAV_ROUTING_URL", "https://valhalla1.openstreetmap.de").trimEnd('/')
val communityBaseUrl = setting("PILOTNAV_API_BASE_URL", "").trimEnd('/')

android {
    namespace = "com.pilotnav"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.pilotnav"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "0.3.2"
        buildConfigField("String", "ROUTING_BASE_URL", "\"$routingBaseUrl\"")
        buildConfigField("String", "PILOTNAV_API_BASE_URL", "\"$communityBaseUrl\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.maplibre)
    implementation(libs.play.services.location)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
