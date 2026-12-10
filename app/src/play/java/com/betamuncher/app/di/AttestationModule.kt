package com.betamuncher.app.di

import com.betamuncher.app.attestation.PlayIntegrityAttestation
import com.betamuncher.app.data.remote.SyncAttestation
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Play flavor only — F-Droid binds NoSyncAttestation from app/src/fdroid. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AttestationModule {

    @Binds
    @Singleton
    abstract fun bindSyncAttestation(impl: PlayIntegrityAttestation): SyncAttestation
}
