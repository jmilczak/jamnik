plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "pl.jamnik.reardisplay"
    compileSdk = 35

    defaultConfig {
        applicationId = "pl.jamnik.reardisplay"
        minSdk = 30
        targetSdk = 35
        // numer kolejnego budowania na GitHubie – telefon i launcher widzą każdą wersję jako nową
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "1.$build"
    }
    // Stały klucz podpisu – dzięki niemu każda nowa wersja instaluje się na poprzednią
    signingConfigs {
        create("jamnik") {
            storeFile = file("jamnik.keystore")
            storePassword = "jamnik123"
            keyAlias = "jamnik"
            keyPassword = "jamnik123"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("jamnik") }
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("jamnik") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
