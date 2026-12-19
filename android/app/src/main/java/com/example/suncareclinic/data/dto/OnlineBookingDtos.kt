package com.example.suncareclinic.data.dto

data class OnlineSlotDto(
    val slotId: Long, val doctorName: String, val startsAt: String, val endsAt: String, val amount: String,
)

data class OnlineHoldRequestDto(
    val specialtyId: Long, val date: String, val shiftId: Long, val slotId: Long?, val startsAt: String?,
)

data class OnlineHoldDto(val code: String)
data class OnlineCheckoutDto(val payUrl: String?, val qrCodeData: String?, val expiresAt: String?)
data class OnlineBookingStatusDto(
    val holdStatus: String, val expiresAt: String, val invoiceCode: String,
    val amount: String, val paymentStatus: String?, val appointment: OnlineBookedAppointmentDto?,
    val refunds: List<OnlineBookingRefundDto>,
)
data class OnlineBookedAppointmentDto(val code: String)
data class OnlineBookingRefundDto(val code: String, val status: String, val amount: String)

data class OnlineCancellationDto(val status: String, val refunds: List<OnlineBookingRefundDto>)
data class OnlinePrevisitDto(
    val symptoms: String?, val symptomProgression: String?, val currentMedications: String?,
    val otherNotes: String?, val submittedAt: String?,
)
data class OnlinePrevisitRequestDto(
    val symptoms: String, val symptomProgression: String, val currentMedications: String, val otherNotes: String,
)
