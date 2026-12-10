package com.betamuncher.app.di

import com.betamuncher.app.data.remote.NoSyncAttestation
import com.betamuncher.app.data.remote.SyncAttestation
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** F-Droid links no Google Play SDK, so uploads are never attested. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AttestationModule {

    @Binds
    abstract fun bindSyncAttestation(impl: NoSyncAttestation): SyncAttestation
}
