plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.datapulse.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.datapulse.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.2.1"
    }
    // Stable debug signing: every CI build signs with the same committed debug
    // keystore (base64 text, decoded at configuration time) so new APKs
    // install over old ones. Debug only — never use for release.
    signingConfigs {
        getByName("debug") {
            val encoded = file("debug.keystore.b64").readText().replace("\\s".toRegex(), "")
            val decoded = layout.buildDirectory.file("debug.keystore").get().asFile
            decoded.parentFile.mkdirs()
            decoded.writeBytes(java.util.Base64.getDecoder().decode(encoded))
            storeFile = decoded
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storeType = "PKCS12"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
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
