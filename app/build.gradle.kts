import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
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

/** Comma-separated consumable product ids for the tip jar; falls back to the default tiers. */
fun donationProductIds(): String = secretProperty("DONATION_PRODUCT_IDS")
    .ifBlank { "donate_small,donate_medium,donate_large" }

/** Google Cloud project number linked to the Play Console app; 0 leaves Play Integrity off. */
fun playIntegrityCloudProjectNumber(): Long = secretProperty("PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER")
    .toLongOrNull()?.takeIf { it > 0 } ?: 0L

fun secretProperty(key: String): String = findProperty(key)?.toString()?.takeIf { it.isNotBlank() }
    ?: readLocalProperty(key)?.takeIf { it.isNotBlank() }
    ?: ""

android {
    namespace = "com.betamuncher.app"
    compileSdk {
        // 37.2: Compose 1.13 refuses to compile against anything older. Does not change targetSdk.
        version = release(37) { minorApiLevel = 2 }
    }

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

    // The flavor axis is the DISTRIBUTION CHANNEL, not a feature tier. Both flavors ship every
    // feature; they differ only in which third-party SDKs they are allowed to link. BetaMuncher
    // retired its paid tier in ADR-0012 -- do not reintroduce feature gating here.
    flavorDimensions += "channel"
    productFlavors {
        create("fdroid") {
            dimension = "channel"
            // F-Droid / sideload. Links neither analytics SDK nor Play Billing, both of which
            // are F-Droid anti-features. Deliberately no SENTRY_DSN / POSTHOG_API_KEY
            // BuildConfig fields: this APK never links either SDK, so baking the keys in would
            // leak them to `strings` for no benefit. RealAnalyticsManager (which reads them) is
            // play-only source. Enforced by verifyFdroidFlavorIsClean below.
        }
        create("play") {
            dimension = "channel"
            // Google Play. Analytics keys are play-flavor only; blank values make the SDKs skip
            // init.
            buildConfigField("String", "SENTRY_DSN", "\"${secretProperty("SENTRY_DSN")}\"")
            buildConfigField("String", "POSTHOG_API_KEY", "\"${secretProperty("POSTHOG_API_KEY")}\"")
            // Consumable in-app products backing the tip jar. Blank/unavailable products omit
            // the Play support section entirely. External funding links are F-Droid-only
            // (ADR-0014) and never appear in this flavor.
            buildConfigField(
                "String",
                "DONATION_PRODUCT_IDS",
                "\"${donationProductIds()}\"",
            )
            // Attests crowdsource uploads with Google Play Integrity (core SyncAttestation). Not a
            // secret: a project number identifies, it does not authorize. 0 leaves it off.
            buildConfigField(
                "long",
                "PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER",
                "${playIntegrityCloudProjectNumber()}L",
            )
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

    // Analytics SDKs, Play Billing and Play Integrity — play flavor only, so the F-Droid APK never
    // links them.
    "playImplementation"(libs.sentry.android)
    "playImplementation"(libs.posthog.android)
    "playImplementation"(libs.billing.ktx)
    "playImplementation"(libs.play.integrity)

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

    // JVM unit tests cover flavor-specific sources that :core cannot link, including Play
    // purchase recovery in src/testPlay. CI runs testFdroidDebugUnitTest / testPlayDebugUnitTest.
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

// ---------------------------------------------------------------------------------------------
// F-Droid flavor third-party SDK guard
// ---------------------------------------------------------------------------------------------
// README, SECURITY and the F-Droid story all promise that the F-Droid APK links neither Sentry,
// PostHog, nor Google Play Billing. Today that rests entirely on the three `playImplementation`
// lines above: a single `implementation(...)` typo, or a transitive pull from any future
// dependency, would ship an F-Droid anti-feature and make the documentation false, silently.
// Nothing else in the build checks it, so this task does.
//
// Billing is on this list for the same reason as the analytics SDKs, and additionally because
// PlayDonationManager lives in app/src/play precisely so the F-Droid build cannot reach it.
//
// It inspects the resolved *runtime* classpath of the free release variant — the exact artifact
// set that gets dexed into the APK — rather than the text of this build file, so a transitive
// arrival is caught just as loudly as a direct one.
val forbiddenFdroidFlavorGroups = listOf(
    "io.sentry",
    "com.posthog",
    "com.android.billingclient",
    // Play Integrity and the Play services libraries it pulls in. Proprietary Google SDKs, which
    // F-Droid's main repository refuses.
    "com.google.android.play",
    "com.google.android.gms",
)

// `fdroidReleaseRuntimeClasspath` is created by AGP per variant and does not exist while this
// script is being evaluated, so the variant API is used to reach it rather than
// configurations.named(...).
androidComponents.onVariants(
    androidComponents.selector().withBuildType("release").withFlavor("channel" to "fdroid"),
) { variant ->
    // The dependency *graph* is walked rather than the resolved artifacts: asking for artifacts
    // requires an artifactType attribute and fails with a variant-ambiguity error, and the graph
    // is the more honest question anyway — it contains every module that ends up on the runtime
    // classpath, transitive ones included.
    val components: Provider<List<String>> =
        variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map { root ->
            val seen = linkedSetOf<String>()
            val queue = ArrayDeque(listOf(root))
            while (queue.isNotEmpty()) {
                queue.removeFirst().dependencies
                    .filterIsInstance<ResolvedDependencyResult>()
                    .forEach { dependency ->
                        if (seen.add(dependency.selected.id.displayName)) {
                            queue.addLast(dependency.selected)
                        }
                    }
            }
            seen.toList()
        }
    val forbidden = forbiddenFdroidFlavorGroups

    val guard = tasks.register("verifyFdroidFlavorIsClean") {
        group = "verification"
        description =
            "Fails if the F-Droid release runtime classpath contains Sentry, PostHog, Play " +
            "Billing, or Google Play / Play services libraries. The F-Droid APK must link none of them."

        // Recording the classpath as an input makes the task re-run whenever a dependency
        // changes instead of going stale the first time it passes.
        inputs.property("fdroidReleaseRuntimeComponents", components)
        inputs.property("forbiddenGroups", forbidden)
        val report = layout.buildDirectory.file("reports/fdroid-flavor-sdk-guard.txt")
        outputs.file(report)

        doLast {
            val resolved = components.get()
            val offenders = resolved.filter { component ->
                val group = component.substringBefore(':')
                forbidden.any { group == it || group.startsWith("$it.") }
            }
            report.get().asFile.apply {
                parentFile.mkdirs()
                writeText(
                    buildString {
                        appendLine("fdroid release runtime classpath: ${resolved.size} components")
                        appendLine("forbidden groups: ${forbidden.joinToString(", ")}")
                        appendLine(
                            if (offenders.isEmpty()) {
                                "result: OK - no forbidden SDK on the fdroid classpath"
                            } else {
                                "result: FAIL - ${offenders.joinToString(", ")}"
                            },
                        )
                    },
                )
            }
            if (offenders.isNotEmpty()) {
                error(
                    buildString {
                        appendLine("F-Droid flavor must not link these SDKs, but found:")
                        offenders.forEach { appendLine("  - $it") }
                        appendLine(
                            "The F-Droid APK is documented as free of trackers and " +
                                "proprietary billing. Move the dependency to " +
                                "`playImplementation`, or exclude the transitive pull, then " +
                                "re-run :app:verifyFdroidFlavorIsClean.",
                        )
                    }.trim(),
                )
            }
            logger.lifecycle(
                "F-Droid flavor SDK guard: OK (${resolved.size} runtime components, none in " +
                    forbidden.joinToString("/") + ")",
            )
        }
    }

    tasks.named("check") { dependsOn(guard) }
}

sentry {
    org.set(secretProperty("SENTRY_ORG"))
    projectName.set(secretProperty("SENTRY_PROJECT"))
    authToken.set(secretProperty("SENTRY_AUTH_TOKEN"))
    autoUploadProguardMapping.set(secretProperty("SENTRY_AUTH_TOKEN").isNotBlank())
    autoInstallation.enabled.set(false)
    tracingInstrumentation.enabled.set(false)
}

// Resolved here, during configuration, and captured as a plain Boolean — deliberately NOT read
// inside the doFirst below.
//
// This project runs with org.gradle.configuration-cache=true. Touching the `android` extension from
// a task action is not configuration-cache compatible: the Project is not available at execution
// time, so the generated accessor is handed a null target and the build dies with
//
//     Parameter specified as non-null is null: method RuntimeKt.extensionOf, parameter target
//
// That happens while *reading* signingConfigs, i.e. before this guard can evaluate anything — so
// `assemblePlayRelease` and `bundlePlayRelease` failed unconditionally, including when signing was
// configured correctly, and reported a Gradle internals error instead of the actionable message
// below. A captured Boolean serializes into the configuration cache without touching the extension.
//
// `signingConfigs` is populated earlier in this same script from local.properties, so it is fully
// resolved by now; buildTypes.release performs the identical check to decide whether to attach the
// config at all.
val releaseSigningConfigured = android.signingConfigs.findByName("release")?.storeFile?.exists() == true

tasks.matching { it.name == "bundlePlayRelease" || it.name == "assemblePlayRelease" }.configureEach {
    // Copied into a local first. Referring to the script-level val directly from inside doFirst
    // captures the *build script object* rather than the value, and the configuration cache has no
    // script instance to hand back at execution time:
    //
    //     Cannot invoke "Build_gradle.getReleaseSigningConfigured()" because "this.this$0" is null
    //
    // configureEach runs during configuration, so reading it here is safe; the lambda below then
    // closes over a plain Boolean.
    val signingConfigured = releaseSigningConfigured
    doFirst {
        if (!signingConfigured) {
            error(
                "Release signing is not configured. Add RELEASE_* keys to local.properties " +
                    "(see local.properties.example) before building for Play Store upload.",
            )
        }
    }
}
