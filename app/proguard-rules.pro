# Room entities and database classes
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Google Tink (used by androidx.security:security-crypto)
-dontwarn com.google.errorprone.annotations.**

# OkHttp (ships own rules but needs dontwarn for optional deps)
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Analytics SDKs — play flavor only. No-ops on the fdroid flavor (classes absent).
# Deliberately NO blanket `-keep class io.sentry.**/com.posthog.**` rules: both SDKs ship
# their own consumer ProGuard rules, and keeping every class disables shrinking and
# obfuscation for two entire SDKs. Only the -dontwarn entries are needed here, so the fdroid
# flavor (where neither SDK is on the classpath) does not fail on missing references.
-dontwarn io.sentry.**
-dontwarn com.posthog.**
