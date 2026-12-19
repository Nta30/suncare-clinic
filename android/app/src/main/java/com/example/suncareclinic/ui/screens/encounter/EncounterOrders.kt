package com.example.suncareclinic.ui.screens.encounter

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.example.suncareclinic.data.dto.*
import com.example.suncareclinic.data.repository.ApiResult
import com.example.suncareclinic.data.repository.DoctorEncounterRepository
import com.example.suncareclinic.ui.components.*
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun EncounterOrders(
    viewModel: EncounterClinicalViewModel,
    state: EncounterClinicalUiState,
    writable: Boolean,
    onSessionExpired: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<ClinicalOrderOptionDto?>(null) }
    var room by remember { mutableStateOf<ClinicalRoomDto?>(null) }
    var indication by rememberSaveable { mutableStateOf("") }
    val pending = state.orderPending
    var cancellationId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.orderCreated) {
        if (state.orderCreated) {
            editing = false
            selected = null
            room = null
            indication = ""
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SuncareSectionHeading("Chỉ định cận lâm sàng")
        if (writable && pending == null && state.cancellationPending == null) {
            SuncareButton("Thêm chỉ định", {
                editing = true
                viewModel.searchOrderOptions(search)
            })
        }
        if (pending != null && !state.orderSaving) {
            SuncareInlineBanner("Chưa xác minh được kết quả tạo chỉ định.", BadgeTone.Warning)
            SuncareButton("Thử lại chỉ định", viewModel::retryOrder)
        }
        if (state.cancellationPending != null && !state.orderSaving) {
            SuncareButton("Thử lại hủy chỉ định", viewModel::retryCancellation)
        }
        state.orderError?.let { SuncareInlineBanner(it, BadgeTone.Danger) }
        if (state.orderSaving) SuncareLoadingView(message = "Đang gửi chỉ định…")
        if (state.orderCreated) SuncareInlineBanner("Đã thêm chỉ định.", BadgeTone.Success)
        when (val orders = state.orders) {
            null -> SuncareLoadingView(message = "Đang tải chỉ định…")
            is ApiResult.Error -> SuncareErrorView(message = orders.message, onRetry = viewModel::loadOrders)
            is ApiResult.Success -> {
                TextButton(onClick = viewModel::loadOrders) { Text("Làm mới chỉ định") }
                if (orders.data.isEmpty()) SuncareEmptyView("Chưa có chỉ định", "Các dịch vụ được chỉ định sẽ xuất hiện tại đây.")
                for (order in orders.data) {
                    SuncareCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SuncareSectionHeading(order.serviceName, description = order.code)
                            val label = when (order.status) {
                                "PENDING_PAYMENT" -> "Chờ thanh toán"
                                "READY" -> "Sẵn sàng"
                                "IN_PROGRESS" -> "Đang thực hiện"
                                "COMPLETED" -> "Hoàn tất"
                                "CANCELLED" -> "Đã hủy"
                                else -> order.status
                            }
                            StatusBadge(label = label, tone = if (order.status == "COMPLETED") BadgeTone.Success else BadgeTone.Neutral)
                            Text(listOfNotNull(order.departmentName, order.roomName).joinToString(" · "))
                            Text("Phí dịch vụ: ${formatClinVnd(order.amount)}")
                            order.outstandingAmount?.let { Text("Còn phải thu: ${formatClinVnd(it)}") }
                            order.invoiceCode?.let { Text("Hóa đơn: $it") }
                            order.expiresAt?.let { Text("Hạn thực hiện: ${formatClinDateTime(it)}") }
                            order.indication?.takeIf { it.isNotBlank() }?.let { Text(it) }
                            if (order.status == "CANCELLED" ||
                                (writable && order.status in setOf("PENDING_PAYMENT", "READY") &&
                                    pending == null && state.cancellationPending == null)) {
                                TextButton(onClick = { cancellationId = order.id }) {
                                    Text(if (order.status == "CANCELLED") "Xem hoàn tiền" else "Hủy chỉ định")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (editing && writable && pending == null) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Thêm chỉ định") },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SuncareTextField(label = "Tên hoặc mã dịch vụ", value = search, onValueChange = { search = it })
                    TextButton(onClick = {
                        selected = null
                        room = null
                        viewModel.searchOrderOptions(search)
                    }) { Text("Tìm dịch vụ") }
                    when (val options = state.orderOptions) {
                        null -> SuncareLoadingView(message = "Đang tải dịch vụ…")
                        is ApiResult.Error -> Text(options.message)
                        is ApiResult.Success -> if (selected == null) {
                            if (options.data.isEmpty()) Text("Không có dịch vụ phù hợp.")
                            options.data.forEach { option ->
                                TextButton(onClick = { selected = option; room = null }) {
                                    Text("${option.name} · ${formatClinVnd(option.amount)}")
                                }
                            }
                        }
                    }
                    selected?.let { option ->
                        Text(option.name, style = MaterialTheme.typography.titleMedium)
                        Text("Chọn phòng thực hiện")
                        if (option.rooms.isEmpty()) Text("Chưa có phòng phù hợp.")
                        option.rooms.forEach { choice ->
                            TextButton(onClick = { room = choice }) {
                                Text((if (room == choice) "✓ " else "") + "${choice.roomName} · ${choice.departmentName}")
                            }
                        }
                        if (room != null) SuncareTextField(
                            label = "Lý do chỉ định", value = indication,
                            onValueChange = { indication = it.take(2000) }, singleLine = false,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = selected != null && room != null && !state.orderSaving, onClick = {
                    val option = selected ?: return@TextButton
                    val choice = room ?: return@TextButton
                    editing = false
                    viewModel.createOrder(CreateClinicalOrderDto(option.serviceId, choice.departmentId, choice.roomId, indication.trim()))
                }) { Text("Xác nhận chỉ định") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Quay lại") } },
        )
    }
    cancellationId?.let { id ->
        ClinicalCancellationDialog(id, viewModel, onSessionExpired) { cancellationId = null }
    }
}

@Composable
private fun ClinicalCancellationDialog(
    id: Long,
    viewModel: EncounterClinicalViewModel,
    onSessionExpired: () -> Unit,
    onClose: () -> Unit,
) {
    var result by remember(id) { mutableStateOf<ApiResult<ClinicalCancellationDto>?>(null) }
    var reason by rememberSaveable(id) { mutableStateOf("CLINICAL_DECISION") }
    var note by rememberSaveable(id) { mutableStateOf("") }
    LaunchedEffect(id) {
        val loaded = viewModel.readOrderCancellation(id)
        ensureActive()
        if (loaded is ApiResult.Error && loaded.status == 401) onSessionExpired()
        result = loaded
    }
    val order = (result as? ApiResult.Success)?.data
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (order?.status == "CANCELLED") "Hoàn tiền chỉ định" else "Hủy chỉ định") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                when (val current = result) {
                    null -> SuncareLoadingView()
                    is ApiResult.Error -> Text(current.message)
                    is ApiResult.Success -> {
                        if (current.data.status == "CANCELLED") {
                            if (current.data.refundRequests.isEmpty()) Text("Không có yêu cầu hoàn tiền.")
                            current.data.refundRequests.forEach { refund ->
                                Text("#${refund.id} · ${formatClinVnd(refund.amount.toPlainString())} · ${refund.status}")
                            }
                        } else {
                            TextButton(onClick = { reason = "CLINICAL_DECISION" }) {
                                Text(if (reason == "CLINICAL_DECISION") "✓ Quyết định chuyên môn" else "Quyết định chuyên môn")
                            }
                            TextButton(onClick = { reason = "PATIENT_REQUEST" }) {
                                Text(if (reason == "PATIENT_REQUEST") "✓ Bệnh nhân yêu cầu" else "Bệnh nhân yêu cầu")
                            }
                            SuncareTextField(label = "Ghi chú hủy", value = note, onValueChange = { note = it.take(1000) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (order != null && order.status in setOf("PENDING_PAYMENT", "READY")) {
                TextButton(enabled = note.isNotBlank(), onClick = {
                    viewModel.cancelOrder(id, CancelClinicalOrderDto(order.version, reason, note.trim()))
                    onClose()
                }) { Text("Xác nhận hủy") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Đóng") } },
    )
}

@Composable
internal fun EncounterResults(
    id: Long,
    repository: DoctorEncounterRepository,
    viewModel: EncounterClinicalViewModel,
    state: EncounterClinicalUiState,
    writable: Boolean,
    onSessionExpired: () -> Unit,
) {
    var selection by rememberSaveable(id) { mutableStateOf<Long?>(null) }
    var attachment by remember(selection) { mutableStateOf<ClinicalAttachmentDto?>(null) }
    var assessment by rememberSaveable(id, selection) { mutableStateOf("") }
    var refresh by remember(id) { mutableIntStateOf(0) }
    var list by remember(id) { mutableStateOf<ApiResult<List<ClinicalResultSummaryDto>>?>(null) }
    var detail by remember(id, selection) { mutableStateOf<ApiResult<ClinicalResultDetailDto>?>(null) }
    LaunchedEffect(id, selection, refresh, state.reviewRevision) {
        val resultId = selection
        if (resultId == null) {
            list = null
            val result = repository.getClinicalResults(id)
            ensureActive()
            if (result is ApiResult.Error && result.status == 401) onSessionExpired()
            list = result
        } else {
            detail = null
            val result = repository.getClinicalResult(id, resultId)
            ensureActive()
            if (result is ApiResult.Error && result.status == 401) onSessionExpired()
            detail = result
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SuncareSectionHeading("Kết quả cận lâm sàng", description = "Kết quả đã phát hành")
        state.reviewError?.let { SuncareInlineBanner(it, BadgeTone.Danger) }
        if (state.reviewSaving) {
            SuncareLoadingView(message = "Đang gửi đánh giá…")
        } else if (state.reviewPending != null) {
            SuncareInlineBanner("Chưa xác minh được đánh giá kết quả.", BadgeTone.Warning)
            SuncareButton("Thử lại đánh giá", viewModel::retryReview)
        }
        if (selection == null) {
            when (val result = list) {
                null -> SuncareLoadingView()
                is ApiResult.Error -> SuncareErrorView(message = result.message, onRetry = { refresh++ })
                is ApiResult.Success -> {
                    TextButton(onClick = { refresh++ }) { Text("Làm mới kết quả") }
                    if (result.data.isEmpty()) SuncareEmptyView("Chưa có kết quả", "Kết quả sẽ xuất hiện sau khi được phát hành.")
                    result.data.forEach { summary ->
                        SuncareCard {
                            SuncareSectionHeading(summary.serviceName, description = "Phiên bản ${summary.versionNo}")
                            TextButton(onClick = { selection = summary.resultId }) { Text("Xem kết quả") }
                        }
                    }
                }
            }
        } else {
            TextButton(onClick = { selection = null }) { Text("Về danh sách kết quả") }
            when (val result = detail) {
                null -> SuncareLoadingView()
                is ApiResult.Error -> SuncareErrorView(message = result.message, onRetry = { refresh++ })
                is ApiResult.Success -> {
                    val item = result.data
                    SuncareCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SuncareSectionHeading(item.serviceName, description = if (item.current) "Kết quả hiện hành" else "Phiên bản cũ")
                            item.result.description?.takeIf { it.isNotBlank() }?.let { Text(it) }
                            item.result.conclusion?.takeIf { it.isNotBlank() }?.let { Text("Kết luận: $it") }
                            item.review?.let { Text("Đánh giá: ${it.assessment} · ${formatClinDateTime(it.reviewedAt)}") }
                        }
                    }
                    item.result.values.forEach { value ->
                        SuncareCard {
                            Text(value.analyteName, style = MaterialTheme.typography.titleMedium)
                            Text(listOfNotNull(value.numericValue?.toPlainString() ?: value.textValue, value.unit).joinToString(" "))
                            value.referenceText?.takeIf { it.isNotBlank() }?.let { Text("Tham chiếu: $it") }
                        }
                    }
                    item.attachments.orEmpty().forEach { file ->
                        TextButton(onClick = { attachment = file }) { Text("Xem ảnh: ${file.name}") }
                    }
                    if (writable && item.current && item.review == null && state.reviewPending == null) {
                        SuncareCard {
                            SuncareTextField(label = "Nhận xét kết quả", value = assessment,
                                onValueChange = { assessment = it.take(2000) }, singleLine = false)
                            SuncareButton("Xác nhận đã đánh giá", {
                                viewModel.submitReview(item.result.id, ReviewClinicalResultDto(item.result.version, assessment.trim()))
                            }, enabled = assessment.isNotBlank())
                        }
                    }
                }
            }
        }
    }
    val resultId = selection
    val selectedFile = attachment
    if (resultId != null && selectedFile != null) {
        ClinicalAttachmentDialog(selectedFile, { repository.getClinicalAttachment(id, resultId, selectedFile.id) },
            onSessionExpired) { attachment = null }
    }
}

@Composable
private fun ClinicalAttachmentDialog(
    file: ClinicalAttachmentDto,
    fetch: suspend () -> ApiResult<ByteArray>,
    onSessionExpired: () -> Unit,
    onClose: () -> Unit,
) {
    var image by remember(file.id) { mutableStateOf<ImageBitmap?>(null) }
    var error by remember(file.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(file.id) {
        val result = fetch()
        ensureActive()
        when (result) {
            is ApiResult.Error -> {
                if (result.status == 401) onSessionExpired()
                error = result.message
            }
            is ApiResult.Success -> {
                image = withContext(Dispatchers.Default) {
                    val bytes = result.data
                    val options = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                        inSampleSize = 1
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    options.inJustDecodeBounds = false
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) {
                        options.inSampleSize *= 2
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                }
                if (image == null) error = "Không đọc được ảnh kết quả."
            }
        }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text(file.name) }, text = {
        val bitmap = image
        val message = error
        when {
            bitmap != null -> Image(bitmap, contentDescription = file.name, modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp))
            message != null -> Text(message)
            else -> SuncareLoadingView(message = "Đang tải ảnh…")
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Đóng") } })
}
