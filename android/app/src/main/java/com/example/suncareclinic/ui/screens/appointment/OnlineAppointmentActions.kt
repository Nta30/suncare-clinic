package com.example.suncareclinic.ui.screens.appointment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import com.example.suncareclinic.data.dto.*
import com.example.suncareclinic.data.repository.ApiResult
import com.example.suncareclinic.data.repository.OnsiteAppointmentRepository
import com.example.suncareclinic.ui.components.*
import com.example.suncareclinic.ui.screens.encounter.formatClinVnd
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

@Composable
internal fun OnlineAppointmentActions(
    detail: AppointmentScheduleDetailDto,
    repository: OnsiteAppointmentRepository,
    doctor: Boolean,
    onSessionExpired: () -> Unit,
    onCancelled: () -> Unit = {},
) {
    if (detail.visitMode != "ONLINE") return
    val id = detail.appointmentId
    val scope = rememberCoroutineScope()
    var declaration by remember(id) { mutableStateOf<OnlinePrevisitDto?>(null) }
    var cancellation by remember(id) { mutableStateOf<OnlineCancellationDto?>(null) }
    var loading by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var opened by rememberSaveable(id) { mutableStateOf(false) }
    var confirm by rememberSaveable(id) { mutableStateOf(false) }
    var symptoms by rememberSaveable(id) { mutableStateOf("") }
    var progression by rememberSaveable(id) { mutableStateOf("") }
    var medications by rememberSaveable(id) { mutableStateOf("") }
    var notes by rememberSaveable(id) { mutableStateOf("") }
    val booked = detail.appointmentStatus == "BOOKED"
    val unstarted = detail.encounterStatus in setOf("PENDING", "PLANNED")
    val cancelled = detail.appointmentStatus == "CANCELLED"
    val tooLate = detail.startsAt?.let { start ->
        runCatching {
            Duration.between(Instant.now(), OffsetDateTime.parse(start).toInstant()) < Duration.ofHours(24)
        }.getOrDefault(true)
    } ?: true

    fun <T> send(request: suspend () -> ApiResult<T>, success: (T) -> Unit) {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            try {
                when (val result = request()) {
                    is ApiResult.Success -> success(result.data)
                    is ApiResult.Error -> {
                        if (result.status == 401) onSessionExpired()
                        error = result.message
                    }
                }
            } finally { loading = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!cancelled) TextButton(enabled = !loading, onClick = {
            send({
                val result = repository.getPrevisit(id, doctor)
                if (result is ApiResult.Error && result.code == "PREVISIT_NOT_FOUND") {
                    opened = true
                    ApiResult.Success(null)
                } else result
            }) { declaration = it; opened = true }
        }) { Text("Bảng khai trước khám") }
        if (!doctor && booked && !tooLate) {
            TextButton(enabled = !loading, onClick = { confirm = true }) { Text("Hủy lịch trực tuyến") }
        }
        if (!doctor && cancelled) {
            TextButton(enabled = !loading, onClick = {
                send({ repository.getOnlineCancellation(id) }) { cancellation = it }
            }) { Text("Xem yêu cầu hoàn tiền") }
        }
        if (loading) SuncareLoadingView()
        error?.let { SuncareInlineBanner(it, BadgeTone.Danger) }
        cancellation?.refunds?.forEach { Text("${it.code} · ${formatClinVnd(it.amount)} · ${it.status}") }
        if (opened) {
            val saved = declaration
            SuncareSectionHeading("Bảng khai trước khám")
            if (saved != null) {
                Text("Triệu chứng: ${saved.symptoms.orEmpty()}")
                Text("Diễn tiến: ${saved.symptomProgression.orEmpty()}")
                saved.currentMedications?.takeIf { it.isNotBlank() }?.let { Text("Thuốc đang dùng: $it") }
                saved.otherNotes?.takeIf { it.isNotBlank() }?.let { Text("Ghi chú: $it") }
            } else if (!doctor && booked && unstarted) {
                SuncareTextField(label = "Triệu chứng", value = symptoms, onValueChange = { symptoms = it.take(500) })
                SuncareTextField(label = "Diễn tiến", value = progression, onValueChange = { progression = it.take(500) })
                SuncareTextField(label = "Thuốc đang dùng", value = medications, onValueChange = { medications = it.take(500) })
                SuncareTextField(label = "Ghi chú khác", value = notes, onValueChange = { notes = it.take(500) })
                SuncareButton("Gửi bảng khai", {
                    send({ repository.submitPrevisit(id, OnlinePrevisitRequestDto(
                        symptoms.trim(), progression.trim(), medications.trim(), notes.trim(),
                    )) }) { declaration = it }
                }, enabled = !loading && symptoms.isNotBlank() && progression.isNotBlank())
            } else Text("Chưa có bảng khai.")
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Hủy lịch trực tuyến?") },
        text = { Text("Máy chủ sẽ kiểm tra điều kiện hủy và ghi nhận yêu cầu hoàn tiền nếu đủ điều kiện.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                send({ repository.cancelOnlineAppointment(id) }) { onCancelled() }
            }, enabled = !loading) { Text("Xác nhận hủy") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Giữ lịch") } },
    )
}
