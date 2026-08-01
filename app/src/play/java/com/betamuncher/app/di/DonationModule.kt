package com.betamuncher.app.di

import com.betamuncher.app.donation.DonationManager
import com.betamuncher.app.donation.PlayDonationManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Play flavor only — F-Droid builds bind ExternalLinksDonationManager from app/src/fdroid. */
@Module
@InstallIn(SingletonComponent::class)
abstract class DonationModule {

    @Binds
    @Singleton
    abstract fun bindDonationManager(impl: PlayDonationManager): DonationManager
}
