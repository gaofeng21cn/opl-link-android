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
        versionCode = 10
        versionName = "0.4.0-beta.2"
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
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"base\"")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("release")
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

androidComponents.onVariants { variant ->
    variant.packaging.jniLibs.useLegacyPackaging.set(false)
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
}

dependencies {
    implementation(project(":feature:companion-ui"))
    implementation(project(":core:link-transport"))
    implementation(libs.androidx.activity.compose)
    implementation("androidx.core:core-ktx:1.13.1")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation("io.github.webrtc-sdk:android:150.7871.09")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.7.0")
}
