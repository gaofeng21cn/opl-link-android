import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cn.onepersonlab.opl.link"
    compileSdk = 35

    defaultConfig {
        applicationId = "cn.onepersonlab.opl.link"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        ndk.abiFilters += "arm64-v8a"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("base") {
            dimension = "distribution"
            buildConfigField("boolean", "LOCAL_HOST_ENABLED", "false")
        }
        create("localHost") {
            dimension = "distribution"
            buildConfigField("boolean", "LOCAL_HOST_ENABLED", "true")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
}

dependencies {
    implementation(project(":feature:companion-ui"))
    implementation(libs.androidx.activity.compose)
    "localHostImplementation"(project(":core:local-runtime"))
}
