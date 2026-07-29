package com.betamuncher.app.di

import com.betamuncher.app.analytics.RealAnalyticsManager
import com.betamuncher.app.util.AnalyticsManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Pro flavor only — free builds bind NoOpAnalyticsManager from app/src/free. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AnalyticsModule {

    @Binds
    @Singleton
    abstract fun bindAnalyticsManager(impl: RealAnalyticsManager): AnalyticsManager
}
