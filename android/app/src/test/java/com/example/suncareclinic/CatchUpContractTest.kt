package com.example.suncareclinic

import com.example.suncareclinic.data.api.ApiClient
import com.example.suncareclinic.data.dto.ClinicalResultDetailDto
import com.example.suncareclinic.data.dto.OnlineBookingStatusDto
import com.example.suncareclinic.data.dto.OnlineHoldRequestDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CatchUpContractTest {
    private val gson = ApiClient.gson

    @Test
    fun autoAssignmentOmitsSlotIdAndSendsSelectedStartTime() {
        val body = gson.toJsonTree(OnlineHoldRequestDto(1, "2026-12-04", 2, null, "2026-12-04T01:00:00Z")).asJsonObject
        assertFalse(body.has("slotId"))
        assertEquals("2026-12-04T01:00:00Z", body.get("startsAt").asString)
    }

    @Test
    fun expiredHoldCanHaveRefundWithoutCreatingAppointment() {
        val status = gson.fromJson("""{
            "holdStatus":"EXPIRED", "expiresAt":"2026-12-04T01:05:00Z", "invoiceCode":"INV-TEST",
            "amount":"100000", "paymentStatus":"SUCCEEDED", "appointment":null,
            "refunds":[{"code":"REF-TEST","status":"REQUESTED","amount":"100000"}]
        }""", OnlineBookingStatusDto::class.java)
        assertNull(status.appointment)
        assertEquals("REF-TEST", status.refunds.single().code)
    }

    @Test
    fun keepsExactResultValueAndVersionForReview() {
        val detail = gson.fromJson("""{
            "serviceName":"Dịch vụ thử", "current":true, "review":null,
            "result":{"id":1,"version":"AAAAAAAAB9E=","values":[{"analyteName":"Chỉ số thử","numericValue":0.012345,"unit":"mmol/L"}]}
        }""", ClinicalResultDetailDto::class.java)
        assertEquals("AAAAAAAAB9E=", detail.result.version)
        assertEquals("0.012345", detail.result.values.single().numericValue?.toPlainString())
    }
}
