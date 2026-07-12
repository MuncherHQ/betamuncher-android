import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("io.sentry.android.gradle")
}

fun readLocalProperty(key: String): String? {
    val props = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        props.load(file.inputStream())
    }
    return props.getProperty(key)
}

fun secretProperty(key: String): String =
    findProperty(key)?.toString()?.takeIf { it.isNotBlank() }
        ?: readLocalProperty(key)?.takeIf { it.isNotBlank() }
        ?: ""

android {
    namespace = "com.betamuncher.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.betamuncher.app"
        minSdk = 26
        targetSdk = 37
        // versionCode MUST increase for every Play upload. Scheme: major*10000 + minor*100 + patch.
        versionCode = 100 // 0.1.0
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val storeFilePath = readLocalProperty("RELEASE_STORE_FILE")
            if (storeFilePath != null) {
                storeFile = file(storeFilePath)
                storePassword = readLocalProperty("RELEASE_STORE_PASSWORD")
                keyAlias = readLocalProperty("RELEASE_KEY_ALIAS")
                keyPassword = readLocalProperty("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.findByName("release")
            if (releaseSigning?.storeFile?.exists() == true) {
                signingConfig = releaseSigning
            }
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

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = true
        sarifReport = true
        htmlReport = true
        // ExperimentalDetector crashes on Kotlin 2.3.x FIR resolution (a lint-engine bug,
        // not a code issue). Disable it so lint can run and catch real problems.
        disable += setOf("UnsafeOptInUsageError", "UnsafeOptInUsageWarning")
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

    // Analytics SDKs — pro flavor only, so the free/F-Droid APK never links them.
    "proImplementation"(libs.sentry.android)
    "proImplementation"(libs.posthog.android)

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
    org.set(secretProperty("SENTRY_ORG"))
    projectName.set(secretProperty("SENTRY_PROJECT"))
    authToken.set(secretProperty("SENTRY_AUTH_TOKEN"))
    autoUploadProguardMapping.set(secretProperty("SENTRY_AUTH_TOKEN").isNotBlank())
    autoInstallation.enabled.set(false)
    tracingInstrumentation.enabled.set(false)
}

tasks.matching { it.name == "bundleProRelease" || it.name == "assembleProRelease" }.configureEach {
    doFirst {
        val releaseSigning = android.signingConfigs.findByName("release")
        if (releaseSigning?.storeFile?.exists() != true) {
            error(
                "Release signing is not configured. Add RELEASE_* keys to local.properties " +
                    "(see local.properties.example) before building for Play Store upload.",
            )
        }
    }
}
