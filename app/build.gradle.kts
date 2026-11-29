plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

android {
    namespace = "com.keyro.tvsamba"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.keyro.tvsamba"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            // El dispositivo objetivo (Chromecast HD) es armeabi-v7a. Añade "arm64-v8a"
            // si en el futuro necesitas instalar la app en un dispositivo 64 bits.
            abiFilters += "armeabi-v7a"
        }

        // La interfaz solo existe en español: no empaquetar las ~84 traducciones
        // de AppCompat/Material para recortar resources.arsc.
        resourceConfigurations += listOf("es")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    packaging {
        jniLibs {
            // El .so de FFmpeg ya viene sin secciones de depuración (verificado con
            // la AAR). Se mantiene el keep para no invocar llvm-strip, que falla al
            // arrancar en este entorno de Windows.
            keepDebugSymbols += "**/libffmpegJNI.so"
        }
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
                // Recursos de BouncyCastle (algoritmos post-cuánticos y mensajes X.509)
                // que la app no usa; llegan de forma transitiva con dcerpc.
                "org/bouncycastle/**"
            )
        }
    }
}

ktlint {
    android.set(true)
    ignoreFailures.set(false)
    filter {
        exclude { it.file.path.contains("${layout.buildDirectory.get().asFile.path}") }
    }
}

detekt {
    buildUponDefaultConfig = true
    parallel = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    source.setFrom(files("src/main/java", "src/test/java"))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.media3.common)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    implementation(libs.smbj)
    implementation(libs.dcerpc)
    implementation(files("libs/lib-decoder-ffmpeg-release.aar"))

    testImplementation(libs.junit)
}
