package com.betamuncher.app.di

import com.betamuncher.app.donation.DonationLinks
import com.betamuncher.app.donation.DonationManager
import com.betamuncher.app.donation.ExternalLinksDonationManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * F-Droid flavor only — the play flavor binds PlayDonationManager from app/src/play.
 *
 * Two things are load-bearing here. Binding a manager with no tip tiers is what keeps Google Play
 * Billing off this flavor's classpath entirely, enforced by `:app:verifyFdroidFlavorIsClean`. And
 * this is the *only* place the funding URLs enter the graph: `DonationLinks` lives in this flavor's
 * source set, so the Play variant cannot reach it. See ADR-0014.
 */
@Module
@InstallIn(SingletonComponent::class)
object DonationModule {

    @Provides
    @Singleton
    fun provideDonationManager(): DonationManager =
        ExternalLinksDonationManager(externalLinks = DonationLinks.configured())
}
