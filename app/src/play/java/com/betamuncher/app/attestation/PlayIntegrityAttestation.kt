package com.betamuncher.app.attestation

import android.content.Context
import android.util.Log
import com.betamuncher.app.BuildConfig
import com.betamuncher.app.data.remote.SyncAttestation
import com.google.android.gms.tasks.Task
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager.PrepareIntegrityTokenRequest
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenProvider
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Play flavor only: Google Play Integrity, standard requests. F-Droid binds `NoSyncAttestation`
 * and never links this SDK (`verifyFdroidFlavorIsClean`).
 *
 * Inert until `PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` is set at build time: with the default 0 it
 * returns null and the upload goes out without a token, exactly as before.
 */
@Singleton
class PlayIntegrityAttestation @Inject constructor(@param:ApplicationContext private val context: Context) : SyncAttestation {

    private val mutex = Mutex()
    private var provider: StandardIntegrityTokenProvider? = null

    /** Prepares the token provider once (it is reused until it fails). Sends nothing about uploads. */
    override suspend fun prepare(): Boolean {
        val projectNumber = BuildConfig.PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER
        if (projectNumber <= 0L) return false

        return mutex.withLock {
            provider != null || unavailableOnFailure {
                provider = IntegrityManagerFactory.createStandard(context)
                    .prepareIntegrityToken(
                        PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(projectNumber).build(),
                    )
                    .awaitResult()
                true
            } == true
        }
    }

    override suspend fun token(requestHash: String): String? = mutex.withLock {
        val ready = provider ?: return@withLock null
        unavailableOnFailure {
            ready.request(StandardIntegrityTokenRequest.builder().setRequestHash(requestHash).build())
                .awaitResult()
                .token()
        }
    }

    /** Runs [block]; any failure but the caller's cancellation means no token this time. */
    private suspend fun <T> unavailableOnFailure(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // An expired provider fails every request; prepare a fresh one next time. No device
        // without Play services, or an outage, just means this upload is unattested.
        provider = null
        Log.w(TAG, "Play Integrity token unavailable: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "PlayIntegrity"
    }
}

/**
 * A Play services [Task] as a suspending call, without the coroutines-play-services artifact.
 *
 * Play cancelling its own task is a failure to get a token, not a cancellation of the caller: it
 * resumes with [PlayTaskCancelledException], which [PlayIntegrityAttestation.token] turns into
 * null. Only the caller's own cancellation propagates as a [CancellationException].
 */
private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.resumeWithException(PlayTaskCancelledException()) }
}

private class PlayTaskCancelledException : IllegalStateException("Play services cancelled the task")
