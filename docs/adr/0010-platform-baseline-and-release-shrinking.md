# ADR-0010: minSdk 26 baseline and R8 on release builds

**Status:** Accepted

> Terminology note: this record was written when flavors were named `free`/`pro`.
> [ADR-0012](0012-retire-the-paywall.md) renamed them `fdroid`/`play` under dimension `channel`.
> The baseline (minSdk 26, R8 on release, secrets out of the repo) is unchanged; read "pro" as
> `play` and "free" as `fdroid`.

## Context

The app targets two distribution channels with different expectations — Play Store (pro) and
F-Droid/sideload (free) — from one build. Three baseline choices needed pinning:

- **How far back to support.** The app's whole value is scanning *installed* apps, and package
  visibility, notification channels, and the modern keystore surface all shifted around API 26.
  Supporting API 21–25 would mean a second code path for `EncryptedSharedPreferences`,
  `NotificationChannel`, and `java.util.Base64` — for a shrinking share of devices that mostly
  cannot run a current Play client anyway.
- **Whether to shrink release builds.** The app links Compose, Room, Hilt, WorkManager, OkHttp,
  and (pro only) Sentry and PostHog. Unshrunk, the APK carries a large amount of code no path
  reaches — including, in the pro build, SDK surface the app never calls.
- **Where release secrets live.** Signing credentials and analytics keys must not be in the public
  repository.

## Decision

- **`minSdk = 26`, `targetSdk`/`compileSdk = 37`, Java 17 source/target, JDK 21 toolchain.** API 26
  is the floor, which is what lets `BackendSyncService.signPayload` use `java.util.Base64` and stay
  a pure, unit-testable JVM function ([ADR-0005](0005-per-device-hmac-sync-signing.md)).
- **`isMinifyEnabled = true` and `isShrinkResources = true` on release**, using
  `proguard-android-optimize.txt` plus repo `proguard-rules.pro`. Both flavors are shrunk — this is
  a build-type setting, so the free/F-Droid APK gets the same treatment.
- **Secrets stay out of the repo.** Signing config reads `RELEASE_*` from gitignored
  `local.properties` and is applied only when the keystore file actually exists, so an unsigned
  release build succeeds rather than failing the build for contributors.
- **Analytics keys are pro-flavor `buildConfigField`s only.** The free flavor deliberately declares
  *no* `SENTRY_DSN`/`POSTHOG_API_KEY` fields: the free APK never links either SDK, so baking the
  keys in would expose them to `strings` for no benefit. Blank values make the pro SDKs skip init,
  which is what keeps OSS builds safe.
- **`versionCode` scheme is `major*10000 + minor*100 + patch`** and must increase for every Play
  upload.
- **`lint { abortOnError = true; checkDependencies = true }`** — lint failures break the build, and
  the check crosses module boundaries.

## Consequences

- Devices below API 26 are unsupported. No compatibility shims exist and none should be added
  without revisiting this ADR.
- Minification is a real failure surface: reflection-based paths — Room, Hilt, and anything JSON —
  need keep rules, and a missing rule fails only in a release build, not in debug. Release smoke
  testing is not optional.
- A contributor can build a release APK without any secrets; it is simply unsigned and
  telemetry-free.
- `compileSdk`/`targetSdk` at 37 means each Android release can introduce new behavior changes that
  must be handled at upgrade time rather than deferred.

## Enforced by

- [app/build.gradle.kts](../../app/build.gradle.kts) — sdk levels, build types, flavors, signing, lint
- [core/build.gradle.kts](../../core/build.gradle.kts) — matching `minSdk`/`compileSdk`
- [app/proguard-rules.pro](../../app/proguard-rules.pro)
- `local.properties` (gitignored) — `RELEASE_*`, `SENTRY_DSN`, `POSTHOG_API_KEY`
