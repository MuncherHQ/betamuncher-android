import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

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

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.betamuncher.core"
    compileSdk = 37

    defaultConfig {
        minSdk = 26

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")

        buildConfigField("String", "SYNC_HMAC_SECRET", "\"${secretProperty("SYNC_HMAC_SECRET")}\"")
        buildConfigField("String", "SENTRY_DSN", "\"${secretProperty("SENTRY_DSN")}\"")
        buildConfigField("String", "POSTHOG_API_KEY", "\"${secretProperty("POSTHOG_API_KEY")}\"")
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
        lintConfig = file("lint.xml")
        // ExperimentalDetector crashes on Kotlin 2.3.x FIR resolution (a lint-engine bug,
        // not a code issue). Disable it so lint can run and catch real problems.
        disable += setOf("UnsafeOptInUsageError", "UnsafeOptInUsageWarning")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Compose
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)

    // Material Design 3 Expressive
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    // Google Fonts
    implementation(libs.compose.ui.text.google.fonts)

    // Preview
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    // AndroidX Core
    implementation(libs.core.ktx)
    api(libs.activity.compose)

    // Lifecycle
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)

    // Navigation
    api(libs.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.androidx.compiler)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // WorkManager
    api(libs.work.runtime.ktx)

    // OkHttp
    implementation(libs.okhttp)

    // Coil (app icons)
    implementation(libs.coil.compose)

    // DataStore (settings)
    api(libs.datastore.preferences)

    // Security (encrypted cookie storage)
    implementation(libs.security.crypto)

    // WebView + Custom Tabs
    implementation(libs.webkit)
    implementation(libs.browser)

    // Analytics SDKs (Sentry/PostHog) are pro-flavor only — see app/build.gradle.kts.
    // The free flavor binds NoOpAnalyticsManager and never links them (F-Droid clean).

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
