import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// İmza anahtarı depo dışında: ~/DepremRisk-keys/keystore.properties (veya -PkeystoreProps=...). Yoksa release imzasız kalır.
val keystoreProps = Properties().apply {
    val f = file((findProperty("keystoreProps") as String?) ?: "${System.getProperty("user.home")}/DepremRisk-keys/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "org.depremrisk.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "org.depremrisk.app"
        minSdk = 28 // ImageDecoder: EXIF yönünü uygular
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        // Emülatörde 10.0.2.2 = geliştirme makinesi. Gerçek cihaz: -PapiUrl=http://<ip>:8000
        buildConfigField("String", "API_URL", "\"${project.findProperty("apiUrl") ?: "http://10.0.2.2:8000"}\"")
        // Sunucudaki APP_TOKEN ile aynı olmalı: -PappToken=...
        buildConfigField("String", "APP_TOKEN", "\"${project.findProperty("appToken") ?: ""}\"")
        // Güncel tünel adresini veren gist (ops/publish_url.sh). Boşsa yalnız API_URL / ayar kullanılır.
        buildConfigField("String", "DISCOVERY_URL", "\"${project.findProperty("discoveryUrl") ?: ""}\"")
    }
    signingConfigs {
        if (keystoreProps.isNotEmpty()) create("release") {
            storeFile = file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // android.jar'daki org.json JVM testinde boş
}
