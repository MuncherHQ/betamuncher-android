package com.betamuncher.app.ui.screen.enrollmenthistory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.model.EnrollmentRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class EnrollmentHistoryViewModel @Inject constructor(
    enrollmentHistoryStore: EnrollmentHistoryStore,
) : ViewModel() {

    val records: StateFlow<List<EnrollmentRecord>> = enrollmentHistoryStore.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
