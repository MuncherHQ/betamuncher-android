package com.betamuncher.app.ui.screen.changelog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class ChangelogViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    betaVersionDao: BetaVersionDao,
) : ViewModel() {

    val packageName: String = savedStateHandle.get<String>("packageName") ?: ""
    val appName: String = savedStateHandle.get<String>("appName") ?: packageName

    val versions: StateFlow<List<BetaVersionEntity>> = betaVersionDao
        .getVersionHistory(packageName)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
