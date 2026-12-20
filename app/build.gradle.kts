plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
// Decode the committed debug-only keystore so every CI build shares one
// signature and updates install over the old app.
val ksB64 = file("debug.keystore.b64")
val ksFile = file("debug.keystore")
if (ksB64.exists()) {
    ksFile.writeBytes(java.util.Base64.getMimeDecoder().decode(ksB64.readBytes()))
    try {
        val ks = java.security.KeyStore.getInstance("PKCS12")
        ksFile.inputStream().use { ks.load(it, "android".toCharArray()) }
        println("::warning title=Keystore::loaded aliases=" + ks.aliases().toList())
    } catch (e: Exception) {
        println("::error title=Keystore::" + e.javaClass.simpleName + " " + e.message)
        throw e
    }
}
android {
    namespace = "com.datapulse.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.datapulse.app"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 10) + 100
        versionName = "0.3." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }
    signingConfigs {
        getByName("debug") {
            storeFile = ksFile
            storePassword = "android"
            keyAlias = "AndroidDebugKey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
}
dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}
