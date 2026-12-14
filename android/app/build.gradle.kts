plugins {
    id("com.android.application")
    // Kotlin lo compila AGP (built-in Kotlin desde AGP 9). Este plugin solo
    // agrega el compilador de Compose.
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.antuanetho.toolbox"
    compileSdk = 37
    // Compose 1.13 exige compilar contra 37.1 (API menor, no preview).
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.antuanetho.toolbox"
        minSdk = 26
        targetSdk = 37
        versionCode = 6
        versionName = "0.6.0"
    }

    buildTypes {
        // Sin minify: la app es chica y el árbol de Compose ya son cientos de
        // clases. Ofuscarla no cambia nada y complica el diagnóstico.
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // El BOM fija las versiones de todas las piezas de Compose: se actualiza
    // él solo en lugar de perseguir cinco números distintos.
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")

    // org.json ya viene en Android; para HTTP alcanza HttpURLConnection.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // Pruebas de la lógica pura (direcciones y JSON). `org.json` en las
    // pruebas de JVM es un stub del SDK: se reemplaza por la implementación
    // real para poder parsear de verdad.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
