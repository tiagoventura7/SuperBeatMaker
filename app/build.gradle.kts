plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.tiagoventura.superbeatmaker"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tiagoventura.superbeatmaker"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.6.0"
        // Versão fictícia antiga, só para o teste da atualização no emulador.
        if (project.hasProperty("versaoAntiga")) { versionCode = 1; versionName = listOf(0, 0, 1).joinToString(".") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Chave de testes partilhada: garante que cada APK novo instala por cima do anterior.
    // Para publicar numa loja, usar uma chave privada própria.
    signingConfigs {
        create("beta") {
            storeFile = file("beta.keystore")
            storePassword = "superbeatmaker"
            keyAlias = "beta"
            keyPassword = "superbeatmaker"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("beta") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("beta")
        }
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    // O Python do yt-dlp é executado a partir da pasta de bibliotecas nativas.
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
