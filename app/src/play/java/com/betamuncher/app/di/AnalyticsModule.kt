package com.betamuncher.app.di

import com.betamuncher.app.analytics.RealAnalyticsManager
import com.betamuncher.app.util.AnalyticsManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Play flavor only — F-Droid binds NoOpAnalyticsManager from app/src/fdroid. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AnalyticsModule {

    @Binds
    @Singleton
    abstract fun bindAnalyticsManager(impl: RealAnalyticsManager): AnalyticsManager
}
