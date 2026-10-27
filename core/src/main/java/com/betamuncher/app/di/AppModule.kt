package com.betamuncher.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.MIGRATION_1_2
import com.betamuncher.app.data.local.MIGRATION_2_3
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.data.remote.DeviceIdStore
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.data.remote.SyncSigningKeyStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.CertificatePinner
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    private const val BACKEND_HOST = "betamuncher.com"

    /**
     * Pins the CA root keys behind betamuncher.com, and deliberately nothing below them.
     *
     * The site's certificate comes from Let's Encrypt: the leaf is reissued at least every 90 days,
     * and the intermediate that signs it changes whenever Let's Encrypt reshuffles its hierarchy.
     * A pin on either bricks crowdsourcing — and the deletion worker that carries out a user's
     * request to erase shared data — on every installed copy at the next rotation, until each user
     * updates the app. Root keys outlive those rotations: OkHttp accepts the connection when any
     * certificate in the cleaned chain, from the leaf up to the device's trust anchor, matches.
     *
     * Verified against the live chain on 2026-10-26: betamuncher.com → Let's Encrypt YR1 → ISRG
     * Root YR, with Root YR also served cross-signed by ISRG Root X1. Never add a leaf or
     * intermediate pin here; if the site moves to another CA, add that CA's root before it does.
     */
    private val backendCertificatePinner = CertificatePinner.Builder()
        // ISRG Root YR — roots the chain served today. A cross-signed copy carries the same key,
        // so this matches whether or not the device trusts Root YR directly.
        .add(BACKEND_HOST, "sha256/fk6IOKit1ild5647BH06ujSIq5XbCgqlbYl6ANhhi88=")
        // ISRG Root X1 — cross-signs Root YR, so it is the trust anchor on devices that do not ship
        // Root YR yet; it also roots Let's Encrypt's older RSA intermediates.
        .add(BACKEND_HOST, "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=")
        // ISRG Root X2 — backup, in case the chain moves to Let's Encrypt's ECDSA hierarchy.
        .add(BACKEND_HOST, "sha256/diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=")
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "betamuncher.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()

    @Provides
    fun provideBetaDao(db: AppDatabase): BetaDao = db.betaDao()

    @Provides
    fun provideWishlistDao(db: AppDatabase): WishlistDao = db.wishlistDao()

    @Provides
    fun provideBetaVersionDao(db: AppDatabase): BetaVersionDao = db.betaVersionDao()

    @Provides
    @Singleton
    @Named("play")
    fun providePlayOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    @Named("backend")
    fun provideBackendOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .certificatePinner(backendCertificatePinner)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideCookieStore(@ApplicationContext context: Context): CookieStore = CookieStore(context)

    @Provides
    @Singleton
    fun provideDeviceIdStore(@ApplicationContext context: Context): DeviceIdStore = DeviceIdStore(context)

    @Provides
    @Singleton
    fun provideSyncSigningKeyStore(@ApplicationContext context: Context): SyncSigningKeyStore = SyncSigningKeyStore(context)

    /**
     * The app's settings DataStore, exposed through Hilt so consumers don't have to reach for the
     * `Context.settingsDataStore` delegate. The delegate caches one instance per process, which
     * makes anything using it directly untestable under Robolectric (the cached store outlives the
     * Context it was built from). Same store, injectable.
     */
    @Provides
    @Singleton
    fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> = context.settingsDataStore
}
