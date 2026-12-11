package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CloudflareBlockedException
import com.example.data.JkAnimeRepository
import com.example.data.ScheduleTimeZoneHelper
import com.example.model.AnimeProvider
import com.example.model.AnimeSchedule
import com.example.model.UserPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ScheduleUiState {
    data object Loading : ScheduleUiState
    data class Success(val schedule: AnimeSchedule) : ScheduleUiState
    data class Error(val message: String, val blockedUrl: String? = null) : ScheduleUiState
}

class ScheduleViewModel(private val repository: JkAnimeRepository) : ViewModel() {

    private val rawUiState = MutableStateFlow<ScheduleUiState>(ScheduleUiState.Loading)
    private val use24HourFormatFlow = MutableStateFlow(true)
    private var userExplicitlySelectedDay = false

    val selectedTimeZoneId: StateFlow<String> = (repository.userPreferences ?: flowOf(UserPreferences()))
        .map { it.scheduleTimeZoneId }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), "")

    val uiState: StateFlow<ScheduleUiState> = combine(
        rawUiState,
        selectedTimeZoneId,
        use24HourFormatFlow
    ) { raw, zoneId, use24Hour ->
        when (raw) {
            is ScheduleUiState.Success -> {
                val targetZone = ScheduleTimeZoneHelper.resolveTargetTimeZone(zoneId)
                ScheduleUiState.Success(
                    ScheduleTimeZoneHelper.convertScheduleToTimeZone(
                        schedule = raw.schedule,
                        targetZone = targetZone,
                        use24Hour = use24Hour
                    )
                )
            }
            else -> raw
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), ScheduleUiState.Loading)

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    val selectedProvider: StateFlow<AnimeProvider> = repository.selectedProvider

    private val _selectedDayIndex = MutableStateFlow(ScheduleTimeZoneHelper.todayMondayFirstIndex())
    val selectedDayIndex: StateFlow<Int> = _selectedDayIndex.asStateFlow()

    private val scrollPositionsByKey = mutableMapOf<String, Pair<Int, Int>>()
    private var loadJob: Job? = null

    fun getScrollPosition(provider: AnimeProvider, dayIndex: Int): Pair<Int, Int> =
        scrollPositionsByKey["${provider.id}:$dayIndex"] ?: (0 to 0)

    fun saveScrollPosition(provider: AnimeProvider, dayIndex: Int, index: Int, offset: Int) {
        scrollPositionsByKey["${provider.id}:$dayIndex"] = index to offset
    }

    init {
        viewModelScope.launch {
            selectedTimeZoneId.collect { zoneId ->
                if (!userExplicitlySelectedDay) {
                    val tz = ScheduleTimeZoneHelper.resolveTargetTimeZone(zoneId)
                    _selectedDayIndex.value = ScheduleTimeZoneHelper.todayMondayFirstIndex(tz)
                }
            }
        }
        viewModelScope.launch {
            selectedProvider.collect { prov ->
                loadSchedule(isRefresh = false, provider = prov)
            }
        }
    }

    fun selectProvider(provider: AnimeProvider) {
        if (repository.selectedProvider.value == provider) return
        repository.setSelectedProvider(provider)
    }

    fun selectDay(index: Int) {
        userExplicitlySelectedDay = true
        _selectedDayIndex.value = index.coerceIn(0, 6)
    }

    fun setUse24HourFormat(use24Hour: Boolean) {
        use24HourFormatFlow.value = use24Hour
    }

    fun setScheduleTimeZoneId(zoneId: String) {
        viewModelScope.launch {
            repository.setScheduleTimeZoneId(zoneId)
            val tz = ScheduleTimeZoneHelper.resolveTargetTimeZone(zoneId)
            if (!userExplicitlySelectedDay) {
                _selectedDayIndex.value = ScheduleTimeZoneHelper.todayMondayFirstIndex(tz)
            }
        }
    }

    fun loadSchedule(
        isRefresh: Boolean = true,
        provider: AnimeProvider = repository.selectedProvider.value
    ) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (isRefresh) {
                _isRefreshing.value = true
            } else {
                rawUiState.value = ScheduleUiState.Loading
            }

            repository.getUnifiedSchedule(forceRefresh = isRefresh, provider = provider)
                .onSuccess { schedule ->
                    rawUiState.value = ScheduleUiState.Success(schedule)
                }
                .onFailure { error ->
                    val blocked = (error as? CloudflareBlockedException)?.targetUrl
                        ?: "${provider.baseUrl}/".takeIf {
                            error.message?.contains("Cloudflare", ignoreCase = true) == true
                        }
                    rawUiState.value = ScheduleUiState.Error(
                        message = error.localizedMessage ?: "No se pudo cargar el calendario",
                        blockedUrl = blocked
                    )
                }
            _isRefreshing.value = false
        }
    }
}
