plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.google.gms.google-services")
}

android {
    namespace = "pe.edu.esan.sportpro"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "pe.edu.esan.sportpro"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    //Navigation Compose
    implementation(libs.androidx.navigation.compose)
    //ViewModel para Compose (MVVM: ViewModel + StateFlow)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // Coil Compose
    implementation("io.coil-kt:coil-compose:2.7.0")
    //Material icons
    implementation("androidx.compose.material:material-icons-core:1.7.8")

    implementation(platform("com.google.firebase:firebase-bom:34.19.0"))
    implementation(libs.firebase.auth)
    // US-012 · Push enviados desde la consola de Firebase (versión del Firebase BoM)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.firestore)
    // US-015 · Resumen con IA (versiones del Firebase BoM):
    // Firebase AI Logic (Gemini Developer API), App Check y Remote Config (modelo y máximo de generaciones)
    implementation(libs.firebase.ai)
    implementation(libs.firebase.config)
    // App Check: Play Integrity para la versión final (release) y el proveedor de DEPURACIÓN solo en debug
    // (emuladores). El proveedor de cada versión se instala en src/debug y src/release (AppCheckSetup.kt).
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}