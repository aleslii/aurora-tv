plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.parcelize")
}

android {
    namespace = "com.aurora.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aurora.tv"
        minSdk = 23
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // Servidor por defecto (más adelante lo dará el plugin). Vacío = se pide al entrar.
        // El servidor va dentro de la app: el cliente no tiene que escribir ninguna dirección.
        // Si algún día cambia, se cambia aquí y se vuelve a compilar.
        buildConfigField("String", "DEFAULT_SERVER", "\"https://luna.mine.nu\"")
        // Repositorio de GitHub donde se publican las actualizaciones (owner/repo). Lo pone el workflow.
        buildConfigField("String", "UPDATE_REPO", "\"" + (System.getenv("GITHUB_REPOSITORY") ?: "") + "\"")
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("AURORA_KEYSTORE_FILE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("AURORA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("AURORA_KEY_ALIAS")
                keyPassword = System.getenv("AURORA_KEY_PASSWORD")
            }
        }
    }

    // Dos versiones ligeras por procesador (ARM 64 y ARM 32) además de la universal de siempre
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    // La universal lleva solo ARM (móviles, teles, Fire TV): las piezas x86/x86_64 solo sirven en
    // emuladores de PC y engordaban el APK unos 3 MB
    packaging {
        jniLibs {
            excludes += setOf("lib/x86/**", "lib/x86_64/**")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val ks = System.getenv("AURORA_KEYSTORE_FILE")
            signingConfig = if (ks != null && file(ks).exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.media3.common.util.UnstableApi")
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Reproductor: media3 al día
    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.10.1")
    implementation("androidx.media3:media3-ui:1.10.1")
    // Decodificadores FFmpeg dentro de la app (AC3, E-AC3, DTS, TrueHD, MP2…): es lo que hace
    // que ningún canal se quede sin sonido sin pedirle al servidor que convierta nada.
    // Compilación de Jellyfin para media3, en Maven Central.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    // Conexión permanente con Jellyfin para recibir los avisos del plugin al momento
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Códigos QR dibujados en el propio aparato (entrada por código)
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
