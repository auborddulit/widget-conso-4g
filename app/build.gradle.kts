plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numéro de build fourni par GitHub Actions (1 en local)
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "fr.auborddulit.widgetconso"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.auborddulit.widgetconso"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    signingConfigs {
        create("perso") {
            // Clé de signature fixe : les mises à jour s'installent par-dessus
            // sans devoir désinstaller l'app.
            storeFile = rootProject.file(System.getenv("KEYSTORE_FILE") ?: "keystore/widgetconso.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "widgetconso"
            keyAlias = System.getenv("KEY_ALIAS") ?: "widgetconso"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "widgetconso"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("perso")
        }
        debug {
            signingConfig = signingConfigs.getByName("perso")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    // Vraie implémentation d'org.json pour les tests JVM (celle d'Android n'est qu'un stub)
    testImplementation("org.json:json:20240303")
}
