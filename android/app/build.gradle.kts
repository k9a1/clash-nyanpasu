import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.nyanpasu.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.nyanpasu.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    // Release builds are signed with the keystore from these environment variables
    // (CI secrets). Without them they fall back to the debug key so the APK still installs.
    signingConfigs {
        create("release") {
            val keystore = System.getenv("NYANPASU_KEYSTORE")
            if (!keystore.isNullOrBlank()) {
                storeFile = file(keystore)
                storePassword = System.getenv("NYANPASU_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NYANPASU_KEY_ALIAS")
                keyPassword = System.getenv("NYANPASU_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (System.getenv("NYANPASU_KEYSTORE").isNullOrBlank())
                signingConfigs.getByName("debug") else signingConfigs.getByName("release")
        }
    }

    // Clash.load(nativeLibraryDir) opens libclash.so by path, so the native libraries
    // must be extracted to disk instead of being mapped straight from the APK.
    packaging { jniLibs { useLegacyPackaging = true } }

    // libclash.so is large; ship one APK per ABI plus a universal one.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

val mihomoVersion = "0.3.14"
val mihomoAar = layout.buildDirectory.file("mihomo/libmihomo-android-v$mihomoVersion.aar")
val mihomoSha256 = "7c3a68a4ef9afcb5018e167dc70fba7485652d0a0e29ba006703cf00fed9e230"

val downloadMihomo by tasks.registering {
    inputs.property("mihomoVersion", mihomoVersion)
    outputs.file(mihomoAar)
    doLast {
        val target = mihomoAar.get().asFile
        target.parentFile.mkdirs()
        val url = "https://github.com/oviron/libmihomo-android/releases/download/v${mihomoVersion}/libmihomo-android-v${mihomoVersion}.aar"
        URL(url).openStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(target.readBytes())
            .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
        check(digest.equals(mihomoSha256, ignoreCase = true)) {
            "Mihomo AAR checksum mismatch: expected $mihomoSha256, got $digest"
        }
    }
}

dependencies {
    implementation(files(mihomoAar).builtBy(downloadMihomo))

    val composeBom = platform("androidx.compose:compose-bom:2026.01.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.9.6")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
