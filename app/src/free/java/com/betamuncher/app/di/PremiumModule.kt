package com.betamuncher.app.di

import com.betamuncher.app.premium.NoOpPremiumFeatures
import com.betamuncher.app.premium.PremiumFeatures
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Free flavor only — pro builds use [PremiumModuleOverride] from the premium module. */
@Module
@InstallIn(SingletonComponent::class)
object PremiumModule {

    @Provides
    @Singleton
    fun providePremiumFeatures(): PremiumFeatures = NoOpPremiumFeatures()
}
