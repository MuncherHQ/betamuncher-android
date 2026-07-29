package com.betamuncher.app.di

import com.betamuncher.app.donation.DonationManager
import com.betamuncher.app.donation.NoOpDonationManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * F-Droid flavor only — the play flavor binds PlayDonationManager from app/src/play.
 *
 * Binding the no-op here is what keeps Google Play Billing off this flavor's classpath entirely.
 * Enforced by `:app:verifyFdroidFlavorIsClean`.
 */
@Module
@InstallIn(SingletonComponent::class)
object DonationModule {

    @Provides
    @Singleton
    fun provideDonationManager(): DonationManager = NoOpDonationManager()
}
