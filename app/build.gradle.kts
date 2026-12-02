import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val signingStore = providers.environmentVariable("OPL_ANDROID_RELEASE_KEYSTORE").orNull?.let(::file)
val signingPassword = providers.environmentVariable("OPL_ANDROID_RELEASE_STORE_PASSWORD").orNull
val signingAlias = providers.environmentVariable("OPL_ANDROID_RELEASE_KEY_ALIAS").orNull
val signingKeyPassword = providers.environmentVariable("OPL_ANDROID_RELEASE_KEY_PASSWORD").orNull
val releaseSigningReady = signingStore?.isFile == true && !signingPassword.isNullOrEmpty() &&
    !signingAlias.isNullOrEmpty() && !signingKeyPassword.isNullOrEmpty()

android {
    namespace = "cn.onepersonlab.opl.link"
    compileSdk = 35

    defaultConfig {
        applicationId = "cn.onepersonlab.opl.link"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.2.2"
        ndk.abiFilters += "arm64-v8a"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = signingStore
                storePassword = signingPassword
                keyAlias = signingAlias
                keyPassword = signingKeyPassword
            }
        }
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

    buildTypes {
        getByName("release") {
            // Phase 0 has no Go receipt. Keep the optional local runtime debug-only
            // until its physical qualification gate is explicitly satisfied.
            buildConfigField("boolean", "LOCAL_HOST_ENABLED", "false")
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("release")
        }
    }

    androidComponents.beforeVariants(androidComponents.selector().all()) { variant ->
        if (variant.name == "localHostRelease") variant.enable = false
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

androidComponents.onVariants { variant ->
    when (variant.productFlavors.firstOrNull { it.first == "distribution" }?.second) {
        "base" -> variant.packaging.jniLibs.useLegacyPackaging.set(false)
        "localHost" -> variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
}

dependencies {
    implementation(project(":feature:companion-ui"))
    "baseImplementation"(project(":core:link-transport"))
    "localHostImplementation"(project(":core:link-transport"))
    implementation(libs.androidx.activity.compose)
    implementation("androidx.core:core-ktx:1.13.1")
    androidTestImplementation(libs.androidx.test.ext.junit)
    "localHostImplementation"(project(":core:local-runtime"))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation("io.github.webrtc-sdk:android:150.7871.09")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.7.0")
}
