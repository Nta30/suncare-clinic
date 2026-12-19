package com.example.suncareclinic.data.dto

import java.math.BigDecimal

data class ClinicalOrderDto(
    val id: Long,
    val code: String,
    val serviceName: String,
    val indication: String?,
    val departmentName: String,
    val roomName: String?,
    val status: String,
    val expiresAt: String?,
    val invoiceCode: String?,
    val amount: String,
    val outstandingAmount: String?,
)

data class ClinicalOrderOptionDto(
    val serviceId: Long,
    val name: String,
    val amount: String,
    val rooms: List<ClinicalRoomDto>,
)

data class ClinicalRoomDto(val roomId: Long, val roomName: String, val departmentId: Long, val departmentName: String)

data class CreateClinicalOrderDto(
    val serviceId: Long,
    val performingDepartmentId: Long,
    val requestedRoomId: Long,
    val indication: String,
)

data class ClinicalOrderCreatedDto(val id: Long)

data class ClinicalResultSummaryDto(
    val resultId: Long, val serviceName: String, val versionNo: Int, val current: Boolean,
)

data class ClinicalResultDetailDto(
    val serviceName: String, val current: Boolean, val result: ClinicalResultDto, val review: ClinicalResultReviewDto?,
    val attachments: List<ClinicalAttachmentDto>?,
)

data class ClinicalAttachmentDto(val id: Long, val name: String, val mediaType: String, val byteSize: Long)

data class ClinicalResultDto(
    val id: Long, val version: String, val description: String?, val conclusion: String?, val values: List<ClinicalResultValueDto>,
)

data class ClinicalResultValueDto(
    val analyteName: String, val numericValue: BigDecimal?, val textValue: String?, val unit: String?, val referenceText: String?,
)

data class ClinicalResultReviewDto(val assessment: String, val reviewedAt: String)

data class ReviewClinicalResultDto(val version: String, val assessment: String)

data class ClinicalCancellationDto(val status: String, val version: String, val refundRequests: List<ClinicalRefundDto>)
data class ClinicalRefundDto(val id: Long, val amount: BigDecimal, val status: String)
data class CancelClinicalOrderDto(val version: String, val reason: String, val note: String)
