import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cn.onepersonlab.opl.link.ui"
    compileSdk = 35

    defaultConfig {
        minSdk = 29
    }

    buildFeatures.compose = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
}

dependencies {
    implementation(project(":core:link-protocol"))
    implementation(project(":core:link-transport"))
    implementation(libs.androidx.activity.compose)
    implementation("com.google.zxing:core:3.5.4")
    api(libs.androidx.material3)
    implementation(libs.androidx.material3.adaptive)
    testImplementation(libs.junit)
}
