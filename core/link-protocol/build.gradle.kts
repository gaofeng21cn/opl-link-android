import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

kotlin {
    jvmToolchain(21)
    compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(11)
}

java {
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    implementation(libs.bcprov)
    testImplementation(libs.junit)
}

tasks.test {
    workingDir = rootDir
    inputs.files(rootProject.fileTree("fixtures/protocol"))
    val nodeModuleRoot = providers.environmentVariable("OPL_NOISE_NODE_MODULE_ROOT")
    inputs.property("noiseNodeModuleRoot", nodeModuleRoot.orElse(""))
    inputs.files(nodeModuleRoot.map { location ->
        fileTree("$location/node_modules/@lukeburns/clatterjs") {
            include("package.json", "dist/**")
        }
    }).optional()
    testLogging {
        events("passed", "skipped", "failed")
    }
}
