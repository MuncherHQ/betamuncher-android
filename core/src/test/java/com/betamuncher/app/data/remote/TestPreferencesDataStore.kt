package com.betamuncher.app.data.remote

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** In-memory durable-state boundary shared by recreated service instances in privacy tests. */
internal class TestPreferencesDataStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
    override val data = MutableStateFlow(initial)
    private val mutex = Mutex()
    var beforeCommit: ((Preferences) -> Unit)? = null

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = mutex.withLock {
        val updated = transform(data.value)
        beforeCommit?.invoke(updated)
        data.value = updated
        updated
    }
}
