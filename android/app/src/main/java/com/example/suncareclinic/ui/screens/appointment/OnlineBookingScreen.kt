package com.example.suncareclinic.ui.screens.appointment

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.suncareclinic.data.dto.OnsiteAppointmentOptionsDto
import com.example.suncareclinic.ui.components.*
import com.example.suncareclinic.ui.screens.encounter.formatClinDateTime
import com.example.suncareclinic.ui.screens.encounter.formatClinVnd
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

@Composable
internal fun OnlineBookingScreen(
    viewModel: OnlineBookingViewModel,
    options: OnsiteAppointmentOptionsDto?,
    reloadOptions: () -> Unit,
    padding: PaddingValues,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var linkError by remember(state.holdCode, state.checkout) { mutableStateOf<String?>(null) }
    val activeHold = state.holdCode
    var now by remember(activeHold) { mutableStateOf(Instant.now()) }

    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) {
            viewModel.acknowledgeSessionExpiry()
            onSessionExpired()
        }
    }
    LaunchedEffect(activeHold, lifecycle) {
        if (activeHold == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = Instant.now()
                delay(1_000)
            }
        }
    }
    LazyColumn(
        modifier = Modifier.suncarePageWidth().imePadding(),
        contentPadding = PaddingValues(20.dp, padding.calculateTopPadding() + 16.dp, 20.dp, padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SuncareScreenHeader("Đặt khám trực tuyến", "Giữ chỗ trong 5 phút, xác nhận sau khi MoMo được đối soát.", Icons.Outlined.Search)
            TextButton(onClick = onBack) { Text("Về khám trực tiếp") }
            (state.error ?: linkError)?.let { SuncareInlineBanner(it, BadgeTone.Danger) }
            if (state.busy) SuncareLoadingView()
        }
        if (activeHold != null) {
            item {
                val current = state.status
                val activeCheckout = state.activeCheckout(now)
                SuncareCard {
                    SuncareSectionHeading(
                        title = if (current?.appointment != null) "Đã xác nhận lịch khám" else "Lượt giữ chỗ",
                        description = activeHold,
                    )
                    current?.let {
                        Text("Hóa đơn ${it.invoiceCode} · ${formatClinVnd(it.amount)}")
                        Text("Hạn giữ chỗ: ${formatClinDateTime(it.expiresAt)}")
                        Text(when (it.holdStatus) {
                            "ACTIVE" -> "Chờ thanh toán"
                            "CONFIRMED" -> "Đã xác nhận"
                            "EXPIRED" -> "Đã hết hạn"
                            else -> it.holdStatus
                        })
                        it.appointment?.let { appointment -> Text("Mã lịch hẹn: ${appointment.code}") }
                        it.refunds.forEach { refund -> Text("Hoàn tiền ${refund.code}: ${formatClinVnd(refund.amount)} · ${refund.status}") }
                    }
                    TextButton(onClick = { viewModel.refresh() }, enabled = !state.busy) { Text("Cập nhật trạng thái") }
                    if (current?.appointment == null) {
                        TextButton(onClick = { viewModel.refresh(reconcile = true) }, enabled = !state.busy) { Text("Đối soát MoMo") }
                    }
                    if (state.canPay(now) && activeCheckout == null) {
                        SuncareButton("Lấy mã thanh toán MoMo", viewModel::prepareCheckout, enabled = !state.busy)
                    }
                    activeCheckout?.let { payment ->
                        MomoQr(payment.qrCodeData)
                        val uri = payment.payUrl?.let(Uri::parse)
                        if (uri?.scheme == "https" && !uri.host.isNullOrBlank()) {
                            SuncareButton("Mở thanh toán MoMo", {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                    .onFailure { linkError = "Thiết bị không mở được trang thanh toán." }
                            }, enabled = !state.busy)
                        }
                    }
                    if (current?.holdStatus == "ACTIVE" && state.holdExpired(now)) {
                        Text("Đã qua hạn giữ chỗ. Cập nhật trạng thái để kiểm tra giao dịch.")
                    }
                    if (state.canStartOver) {
                        TextButton(onClick = viewModel::startOver, enabled = !state.busy) { Text("Tìm lịch khác") }
                    }
                }
            }
        } else {
            item {
                SuncareCard {
                    if (options == null) {
                        SuncareButton("Tải chuyên khoa và ca", reloadOptions)
                    } else {
                        Text("Chuyên khoa")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(options.specialties, key = { it.id }) {
                                FilterChip(selected = state.specialtyId == it.id, enabled = state.editableFilters,
                                    onClick = { viewModel.selectSpecialty(it.id) }, label = { Text(it.name) })
                            }
                        }
                        SuncareTextField(label = "Ngày khám (YYYY-MM-DD)", value = state.date, enabled = state.editableFilters,
                            onValueChange = viewModel::updateDate)
                        Text("Ca khám")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(options.shifts, key = { it.id }) {
                                FilterChip(selected = state.shiftId == it.id, enabled = state.editableFilters,
                                    onClick = { viewModel.selectShift(it.id) }, label = { Text(it.name) })
                            }
                        }
                        SuncareButton("Tìm slot trực tuyến", viewModel::search, enabled = state.canSearch)
                    }
                }
            }
            if (state.retryPending) item { SuncareButton("Thử lại giữ chỗ", { viewModel.reserve() }, enabled = !state.busy) }
            if (state.slots?.isEmpty() == true) item { SuncareEmptyView("Không còn slot phù hợp", "Chọn ngày hoặc ca khác.") }
            items(state.slots.orEmpty(), key = { it.slotId }) { slot ->
                SuncareCard {
                    SuncareSectionHeading(slot.doctorName, description = "${formatClinDateTime(slot.startsAt)} · ${formatClinVnd(slot.amount)}")
                    SuncareButton("Giữ slot này", { viewModel.reserve(slot) }, enabled = state.editableFilters)
                    TextButton(onClick = { viewModel.reserve(slot, auto = true) }, enabled = state.editableFilters) { Text("Tự phân bác sĩ cùng giờ") }
                }
            }
        }
    }
}

@Composable
private fun MomoQr(payload: String?) {
    var bitmap by remember(payload) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(payload) { mutableStateOf(false) }
    LaunchedEffect(payload) {
        if (!payload.isNullOrBlank()) {
            bitmap = withContext(Dispatchers.Default) {
                runCatching {
                    val matrix = QRCodeWriter().encode(
                        payload, BarcodeFormat.QR_CODE, 512, 512,
                        mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.CHARACTER_SET to "UTF-8"),
                    )
                    val pixels = IntArray(matrix.width * matrix.height) { index ->
                        if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
                    }
                    Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
                }.getOrNull()
            }
            failed = bitmap == null
        }
    }
    val qr = bitmap
    when {
        payload.isNullOrBlank() || failed -> Text("Mã QR không khả dụng.")
        qr == null -> Text("Đang tạo mã QR…")
        else -> Image(
            painter = BitmapPainter(qr.asImageBitmap(), filterQuality = FilterQuality.None),
            contentDescription = "Mã QR thanh toán MoMo",
            modifier = Modifier.size(224.dp),
        )
    }
}
