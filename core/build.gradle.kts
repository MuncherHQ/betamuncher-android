import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.betamuncher.core"
    compileSdk {
        // 37.2: Compose 1.13 refuses to compile against anything older. Does not change targetSdk.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 26

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")

        // NOTE: SENTRY_DSN / POSTHOG_API_KEY deliberately live on the app module's *play*
        // flavor, not here. Declaring them on :core compiled them into the F-Droid APK
        // (visible to `strings`) even though the fdroid flavor never links either SDK.
        // See app/build.gradle.kts.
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

    sourceSets {
        // Room's MigrationTestHelper loads schema exports from the *test assets*, not from
        // ksp's `room.schemaLocation` output directory. Without this line
        // `runMigrationsAndValidate()` fails with "Cannot find the schema file in the assets
        // folder", which is why AppDatabaseMigrationTest currently re-creates the old
        // databases by executing the exported `createSql` by hand. Wiring the exports in as
        // assets unblocks MigrationTestHelper for future tests without touching the existing
        // ones.
        getByName("test") {
            assets.directories.add("$projectDir/schemas")
        }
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
    ksp(libs.kotlin.metadata.jvm)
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

    // WebView is the sole sign-in surface. androidx.browser (Custom Tabs) was dropped in
    // ADR-0011: a Custom Tab cannot hand its cookies to the app, so it could never complete login.
    implementation(libs.webkit)

    // Analytics SDKs (Sentry/PostHog) are play-flavor only — see app/build.gradle.kts.
    // The fdroid flavor binds NoOpAnalyticsManager and never links them (F-Droid clean).

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    // androidx.work:work-testing (TestListenableWorkerBuilder / WorkManagerTestInitHelper) is
    // declared in the version catalog as `work-testing` but deliberately NOT wired up here yet:
    // no test uses it — BetaSyncWorkerTest constructs workers directly — so it would be an unused
    // dependency, and it is the one androidx artifact not already in the local Gradle cache, which
    // breaks `:core:testDebugUnitTest` on any machine that cannot reach Google Maven.
    // Uncomment together with the first test that actually needs it:
    // testImplementation(libs.work.testing)
}
