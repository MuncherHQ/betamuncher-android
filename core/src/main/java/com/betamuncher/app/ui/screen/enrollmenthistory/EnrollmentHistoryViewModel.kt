package com.betamuncher.app.ui.screen.enrollmenthistory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.premium.EnrollmentRecord
import com.betamuncher.app.premium.PremiumFeatures
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class EnrollmentHistoryViewModel @Inject constructor(
    premiumFeatures: PremiumFeatures,
) : ViewModel() {

    val records: StateFlow<List<EnrollmentRecord>> = premiumFeatures.getEnrollmentHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
