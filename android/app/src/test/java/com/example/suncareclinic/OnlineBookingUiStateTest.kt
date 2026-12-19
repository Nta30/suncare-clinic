package com.example.suncareclinic

import com.example.suncareclinic.data.dto.OnlineBookedAppointmentDto
import com.example.suncareclinic.data.dto.OnlineBookingStatusDto
import com.example.suncareclinic.data.dto.OnlineCheckoutDto
import com.example.suncareclinic.ui.screens.appointment.OnlineBookingUiState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineBookingUiStateTest {
    private val now = Instant.parse("2026-12-16T08:00:00Z")
    private val status = OnlineBookingStatusDto(
        holdStatus = "ACTIVE",
        expiresAt = now.plusSeconds(60).toString(),
        invoiceCode = "INV01",
        amount = "100000",
        paymentStatus = null,
        appointment = null,
        refunds = emptyList(),
    )
    private val checkout = OnlineCheckoutDto(null, "test-qr", now.plusSeconds(30).toString())
    private val state = OnlineBookingUiState(date = "2026-12-16", status = status, checkout = checkout)

    @Test
    fun qrIsHiddenAtEitherExpiry() {
        assertEquals(checkout, state.activeCheckout(now))
        assertNull(state.activeCheckout(now.plusSeconds(30)))
        val shorterHold = status.copy(expiresAt = now.plusSeconds(10).toString())
        assertNull(state.copy(status = shorterHold).activeCheckout(now.plusSeconds(10)))
    }

    @Test
    fun confirmedAppointmentHidesCheckoutImmediately() {
        val confirmed = status.copy(holdStatus = "CONFIRMED", appointment = OnlineBookedAppointmentDto("APT01"))
        assertNull(state.copy(status = confirmed).activeCheckout(now))
    }

    @Test
    fun pendingRetryLocksSearchFilters() {
        val pending = state.copy(specialtyId = 1, shiftId = 2, retryPending = true)
        assertFalse(pending.editableFilters)
        assertFalse(pending.canSearch)
    }
}
