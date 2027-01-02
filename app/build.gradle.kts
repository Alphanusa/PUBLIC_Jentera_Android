plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.alphanusa.jentera"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.alphanusa.jentera"
        // The first version with variable fonts, which the design uses.
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "0.1.9"
    }

    // The key of a release stays outside the repository; README.md tells how to set it. Without one,
    // the debug key of this machine signs, which is enough to try the app.
    val keystore = providers.gradleProperty("jentera.keystore").orNull
    if (keystore != null) signingConfigs.create("release") {
        storeFile = file(keystore)
        storePassword = providers.gradleProperty("jentera.keystore.password").get()
        keyAlias = providers.gradleProperty("jentera.key.alias").get()
        keyPassword = storePassword
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { compose = true }
    packaging { resources.excludes += "META-INF/{AL2.0,LGPL2.1,versions/9/OSGI-INF/MANIFEST.MF}" }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.core)
    implementation(libs.termlib)
    implementation(libs.unifiedpush)
    implementation(libs.unifiedpush.fcm)
}
