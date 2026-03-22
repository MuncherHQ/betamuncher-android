import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("io.sentry.android.gradle")
}

android {
    namespace = "com.betamuncher.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.betamuncher.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    flavorDimensions += "tier"
    productFlavors {
        create("free") {
            dimension = "tier"
            // Public repo builds this — fully functional free app
        }
        create("pro") {
            dimension = "tier"
            // Play Store release — includes premium module when available
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Configuring Kotlin compiler options via tasks
tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Core module (shared code)
    implementation(project(":core"))

    // Premium module (only for pro flavor, when available)
    if (findProject(":premium") != null) {
        "proImplementation"(project(":premium"))
    }

    // Hilt (needed in app module for @HiltAndroidApp)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Hilt Worker (needed for HiltWorkerFactory injection)
    implementation(libs.hilt.work)
    ksp(libs.hilt.androidx.compiler)

    // Compose BOM (needed for test dependencies)
    val composeBom = platform(libs.compose.bom)
    androidTestImplementation(composeBom)
    debugImplementation(composeBom)

    // UI Tests
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

sentry {
    org.set(findProperty("SENTRY_ORG")?.toString() ?: "")
    projectName.set(findProperty("SENTRY_PROJECT")?.toString() ?: "")
    authToken.set(findProperty("SENTRY_AUTH_TOKEN")?.toString() ?: "")
    autoUploadProguardMapping.set(true)
    autoInstallation.enabled.set(false)
    tracingInstrumentation.enabled.set(false)
}
