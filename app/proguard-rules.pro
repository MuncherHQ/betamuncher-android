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
