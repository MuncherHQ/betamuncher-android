package com.betamuncher.app.di

import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.NoOpAnalyticsManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Free flavor only — pro builds bind RealAnalyticsManager from app/src/pro. */
@Module
@InstallIn(SingletonComponent::class)
object AnalyticsModule {

    @Provides
    @Singleton
    fun provideAnalyticsManager(): AnalyticsManager = NoOpAnalyticsManager()
}
