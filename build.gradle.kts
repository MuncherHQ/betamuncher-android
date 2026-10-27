import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import kotlinx.kover.gradle.plugin.dsl.AggregationType
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jlleitschuh.gradle.ktlint.reporter.ReporterType

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.sentry) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
}

// Quality tooling is applied to every module this repository owns, which since ADR-0012 is all
// of them — the optional `:premium` module from a private sibling repo is gone.
val ownedModules = setOf(":app", ":core")

// Coverage floors. These are RATCHETS, not targets: each is set just below the coverage the
// module actually had when Kover was introduced, so the build fails on a regression and not on
// today's reality. Raise them whenever real coverage moves up; never lower them to make a red
// build green.
val coverageFloors = mapOf(
    // :core holds every feature and almost every unit test. Measured at 21.72% line coverage
    // when Kover was introduced; 20 leaves just enough slack that an unrelated refactor does not
    // trip the build, while any real drop does.
    ":core" to 20,
    // :app is a thin shell (Application, MainActivity, flavor Hilt modules, RealAnalyticsManager,
    // PlayDonationManager). Its unit tests so far are play-only (src/testPlay), while the variant
    // measured here is fdroidDebug, so there is nothing yet for a floor above 0 to protect.
    ":app" to 0,
)

// Kover produces one report per Android build variant. :core is a library (debug/release);
// :app carries the fdroid/play channel dimension, and `fdroid` is the one the public repo has to
// keep honest (no analytics SDK, no billing), so that is the one measured.
val coverageVariants = mapOf(
    ":core" to "debug",
    ":app" to "fdroidDebug",
)

subprojects {
    if (path !in ownedModules) return@subprojects
    val moduleName = name

    apply(plugin = "io.gitlab.arturbosch.detekt")
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "org.jetbrains.kotlinx.kover")

    extensions.configure<KoverProjectExtension> {
        reports {
            filters {
                excludes {
                    // Generated code: measuring Dagger/Hilt/Room/Compose output says nothing
                    // about how well the hand-written code is tested.
                    classes(
                        "*_Factory",
                        "*_Factory\$*",
                        "*_MembersInjector",
                        "*_HiltModules*",
                        "*_Impl",
                        "*_Impl\$*",
                        "hilt_aggregated_deps.*",
                        "dagger.hilt.*",
                        "*.Hilt_*",
                        "*.BuildConfig",
                        "*.ComposableSingletons*",
                        "*.databinding.*",
                        "*.DataBinder*",
                        "*Kt\$*\$*\$*",
                    )
                }
            }

            variant(coverageVariants.getValue(path)) {
                xml {
                    onCheck.set(false)
                    title.set("BetaMuncher :$moduleName coverage")
                }
                html {
                    onCheck.set(false)
                    title.set("BetaMuncher :$moduleName coverage")
                }
                verify {
                    rule("minimum line coverage for :$moduleName") {
                        bound {
                            minValue.set(coverageFloors.getValue(path))
                            coverageUnits.set(CoverageUnit.LINE)
                            aggregationForGroup.set(AggregationType.COVERED_PERCENTAGE)
                        }
                    }
                }
            }
        }
    }

    extensions.configure<DetektExtension> {
        toolVersion = rootProject.libs.versions.detekt.get()
        buildUponDefaultConfig = true
        parallel = true
        config.setFrom(rootProject.file("detekt.yml"))
        baseline = rootProject.file("config/detekt/baseline-$moduleName.xml")
        // The default source set list is src/{main,test}/{java,kotlin} — that silently skips
        // the product-flavor source sets, which is exactly where the fdroid/play split lives.
        source.setFrom(layout.projectDirectory.dir("src"))
        ignoreFailures = false
    }

    extensions.configure<KtlintExtension> {
        version.set(rootProject.libs.versions.ktlint.get())
        // Style lives entirely in .editorconfig (including ktlint_code_style) so the IDE and
        // the CLI agree.
        baseline.set(rootProject.file("config/ktlint/baseline-$moduleName.xml"))
        ignoreFailures.set(false)
        filter {
            exclude { it.file.path.contains("${File.separator}build${File.separator}") }
        }
        reporters {
            reporter(ReporterType.PLAIN)
            reporter(ReporterType.CHECKSTYLE)
        }
    }

    // NOTE: detekt-formatting (ktlint packaged as a detekt ruleset) is deliberately NOT added.
    // The standalone ktlint plugin above already covers formatting; running both means every
    // formatting violation lands in two reports and two baselines that then drift apart.

    tasks.withType<Detekt>().configureEach {
        jvmTarget = JavaVersion.VERSION_17.toString()
        reports {
            html.required.set(true)
            xml.required.set(true)
            sarif.required.set(true)
            txt.required.set(false)
            md.required.set(false)
        }
    }
}

// Convenience entry point so CI (and humans) have one name to run for static analysis.
tasks.register("staticAnalysis") {
    group = "verification"
    description = "Runs detekt and ktlint over the modules this repository owns."
    dependsOn(
        ownedModules.map { "$it:detekt" } + ownedModules.map { "$it:ktlintCheck" },
    )
}

// Single entry point for coverage: runs the unit tests, writes XML + HTML, then enforces the
// floors above.
tasks.register("coverage") {
    group = "verification"
    description = "Generates Kover XML/HTML coverage reports and verifies the coverage floors."
    dependsOn(
        ownedModules.flatMap { module ->
            val variant = coverageVariants.getValue(module).replaceFirstChar { it.uppercase() }
            listOf(
                "$module:koverXmlReport$variant",
                "$module:koverHtmlReport$variant",
                "$module:koverVerify$variant",
            )
        },
    )
}
