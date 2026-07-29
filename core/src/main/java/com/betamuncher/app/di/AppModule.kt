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

    // Pins generated from the live betamuncher.com TLS chain on 2026-07-12.
    private val backendCertificatePinner = CertificatePinner.Builder()
        .add(BACKEND_HOST, "sha256/2qNiQzaSyCMzdjb0Zg2euaOorFO9RvNfKF2IkTqHzLE=")
        .add(BACKEND_HOST, "sha256/nWN7PSep5XDQdge5zK24CnCRXHr3KvzhKEGxsdqCX9E=")
        .add(BACKEND_HOST, "sha256/fk6IOKit1ild5647BH06ujSIq5XbCgqlbYl6ANhhi88=")
        .add(BACKEND_HOST, "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=")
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
    fun providePlayOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    @Named("backend")
    fun provideBackendOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .certificatePinner(backendCertificatePinner)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    fun provideCookieStore(@ApplicationContext context: Context): CookieStore =
        CookieStore(context)

    @Provides
    @Singleton
    fun provideDeviceIdStore(@ApplicationContext context: Context): DeviceIdStore =
        DeviceIdStore(context)

    @Provides
    @Singleton
    fun provideSyncSigningKeyStore(@ApplicationContext context: Context): SyncSigningKeyStore =
        SyncSigningKeyStore(context)

    /**
     * The app's settings DataStore, exposed through Hilt so consumers don't have to reach for the
     * `Context.settingsDataStore` delegate. The delegate caches one instance per process, which
     * makes anything using it directly untestable under Robolectric (the cached store outlives the
     * Context it was built from). Same store, injectable.
     */
    @Provides
    @Singleton
    fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.settingsDataStore
}
