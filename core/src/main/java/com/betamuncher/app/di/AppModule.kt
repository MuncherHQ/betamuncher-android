package com.betamuncher.app.di

import android.content.Context
import androidx.room.Room
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.MIGRATION_1_2
import com.betamuncher.app.data.local.MIGRATION_2_3
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.data.remote.DeviceIdStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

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
}
