package com.example.suncareclinic.ui.screens.appointment

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.suncareclinic.data.dto.OnlineBookingStatusDto
import com.example.suncareclinic.data.dto.OnlineCheckoutDto
import com.example.suncareclinic.data.dto.OnlineHoldRequestDto
import com.example.suncareclinic.data.dto.OnlineSlotDto
import com.example.suncareclinic.data.repository.ApiResult
import com.example.suncareclinic.data.repository.OnsiteAppointmentRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class OnlineBookingUiState(
    val date: String,
    val specialtyId: Long? = null,
    val shiftId: Long? = null,
    val holdCode: String? = null,
    val retryPending: Boolean = false,
    val slots: List<OnlineSlotDto>? = null,
    val status: OnlineBookingStatusDto? = null,
    val checkout: OnlineCheckoutDto? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val sessionExpired: Boolean = false,
) {
    val editableFilters get() = !busy && !retryPending && holdCode == null
    val canSearch get() = editableFilters && specialtyId != null && shiftId != null &&
        runCatching { LocalDate.parse(date.trim()) }.isSuccess
    val canStartOver get() = status?.appointment != null || status?.holdStatus in setOf("EXPIRED", "CANCELLED")

    fun holdExpired(now: Instant) = status?.expiresAt.asInstant()?.isAfter(now) == false

    fun canPay(now: Instant) = status?.holdStatus == "ACTIVE" && status.appointment == null &&
        status.expiresAt.asInstant()?.isAfter(now) == true

    fun activeCheckout(now: Instant) = checkout?.takeIf {
        canPay(now) && it.expiresAt.asInstant()?.isAfter(now) == true
    }

    private fun String?.asInstant() = this?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

internal class OnlineBookingViewModel(
    private val repository: OnsiteAppointmentRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        OnlineBookingUiState(
            date = savedState["date"] ?: LocalDate.now(ZoneId.of("Asia/Saigon")).toString(),
            specialtyId = savedState["specialtyId"],
            shiftId = savedState["shiftId"],
            holdCode = savedState["holdCode"],
            retryPending = savedState.get<String>("holdRequestKey") != null,
        ),
    )
    val uiState = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun selectSpecialty(id: Long) {
        if (!_uiState.value.editableFilters) return
        savedState["specialtyId"] = id
        _uiState.update { it.copy(specialtyId = id, slots = null) }
    }

    fun selectShift(id: Long) {
        if (!_uiState.value.editableFilters) return
        savedState["shiftId"] = id
        _uiState.update { it.copy(shiftId = id, slots = null) }
    }

    fun updateDate(date: String) {
        if (!_uiState.value.editableFilters) return
        savedState["date"] = date
        _uiState.update { it.copy(date = date, slots = null) }
    }

    fun search() {
        val state = _uiState.value
        val specialty = state.specialtyId ?: return
        val shift = state.shiftId ?: return
        if (!state.canSearch) return
        runRequest({ repository.getOnlineSlots(specialty, state.date.trim(), shift) }) { slots ->
            _uiState.update { it.copy(slots = slots) }
        }
    }

    fun reserve(slot: OnlineSlotDto? = null, auto: Boolean = false) {
        val state = _uiState.value
        val specialty = state.specialtyId ?: return
        val shift = state.shiftId ?: return
        if (state.busy || state.holdCode != null) return

        val requestKey = savedState.get<String>("holdRequestKey") ?: run {
            if (slot == null || !state.canSearch || slot !in state.slots.orEmpty()) return
            savedState["slotId"] = if (auto) null else slot.slotId
            savedState["startsAt"] = if (auto) slot.startsAt else null
            UUID.randomUUID().toString().also {
                savedState["holdRequestKey"] = it
                _uiState.update { current -> current.copy(retryPending = true) }
            }
        }
        val request = OnlineHoldRequestDto(specialty, state.date.trim(), shift, savedState["slotId"], savedState["startsAt"])
        runRequest({
            val result = repository.createOnlineHold(requestKey, request)
            if (result is ApiResult.Error && result.status in setOf(400, 403, 404, 409, 422)) {
                clearPendingRequest()
                _uiState.update { it.copy(retryPending = false, slots = null) }
            }
            result
        }, onComplete = {
            if (_uiState.value.holdCode != null) refresh()
        }) { hold ->
            savedState["holdCode"] = hold.code
            clearPendingRequest()
            _uiState.update { it.copy(holdCode = hold.code, retryPending = false) }
        }
    }

    fun refresh(reconcile: Boolean = false) {
        val code = _uiState.value.holdCode ?: return
        runRequest({ if (reconcile) repository.reconcileOnlineHold(code) else repository.getOnlineHold(code) }) { status ->
            _uiState.update { it.copy(status = status) }
        }
    }

    fun prepareCheckout() {
        val state = _uiState.value
        val code = state.holdCode ?: return
        if (!state.canPay(Instant.now())) return
        runRequest({ repository.createOnlineCheckout(code) }) { checkout ->
            _uiState.update { it.copy(checkout = checkout) }
        }
    }

    fun startOver() {
        if (_uiState.value.busy || !_uiState.value.canStartOver) return
        savedState.remove<String>("holdCode")
        _uiState.update { it.copy(holdCode = null, status = null, checkout = null, slots = null, error = null) }
    }

    fun acknowledgeSessionExpiry() {
        _uiState.update { it.copy(sessionExpired = false, checkout = null) }
    }

    private fun clearPendingRequest() {
        savedState.remove<String>("holdRequestKey")
        savedState.remove<Long>("slotId")
        savedState.remove<String>("startsAt")
    }

    private fun <T> runRequest(
        request: suspend () -> ApiResult<T>,
        onComplete: () -> Unit = {},
        onSuccess: (T) -> Unit,
    ) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                when (val result = request()) {
                    is ApiResult.Success -> onSuccess(result.data)
                    is ApiResult.Error -> _uiState.update {
                        it.copy(error = result.message, sessionExpired = result.status == 401)
                    }
                }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
            onComplete()
        }
    }

    companion object {
        fun factory(repository: OnsiteAppointmentRepository) = viewModelFactory {
            initializer { OnlineBookingViewModel(repository, createSavedStateHandle()) }
        }
    }
}
