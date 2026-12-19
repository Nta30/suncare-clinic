package com.example.suncareclinic

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.example.suncareclinic.data.api.ApiClient
import com.example.suncareclinic.data.dto.*
import com.example.suncareclinic.data.local.TokenStorage
import com.example.suncareclinic.ui.screens.appointment.DoctorAppointmentsScreen
import com.example.suncareclinic.ui.screens.appointment.DoctorAppointmentsUiState
import com.example.suncareclinic.ui.screens.appointment.DoctorScheduleSection
import com.example.suncareclinic.ui.theme.SuncareClinicTheme
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Response
import java.io.File
import java.math.BigDecimal

/** Opt-in: AndroidOnsiteFixture provisions and cleans the independent trial database. */
class OnsiteRealApiTest {
    @get:Rule val compose = createComposeRule()

    private fun <T> body(response: Response<T>): T {
        assertTrue("Expected successful HTTP response, got ${response.code()}", response.isSuccessful)
        return requireNotNull(response.body())
    }

    @Test
    fun onsiteBookingOwnershipInvoiceAndCompletionUseRealHttp() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("suncareRealApi") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = ApiClient.gson.fromJson(
            File(context.filesDir, "r06b1-fixture.json").readText(), Fixture::class.java,
        )
        val storage = TokenStorage(context)
        storage.clearToken()
        val api = ApiClient.create(storage)
        suspend fun login(name: String) {
            storage.clearToken()
            storage.saveToken(body(api.login(LoginRequestDto(name, fixture.password))).accessToken)
        }
        val key = fixture.keyPrefix
        val symptoms = "Đau đầu, mệt nhẹ — dữ liệu giả Android R06.b.1"
        try {
            assertEquals("UP", body(api.checkHealth()).status?.uppercase())
            assertEquals(401, api.getPatientAppointments().code())
            login(fixture.patientLogin)
            assertTrue(body(api.getCurrentAccount()).roles.contains("PATIENT"))
            assertTrue(body(api.getOnsiteAppointmentOptions()).specialties.any { it.id == fixture.specialtyId })
            assertTrue(body(api.searchOnsiteAppointmentAvailability(
                specialtyId = fixture.specialtyId, dateFrom = fixture.date, dateTo = fixture.date,
                shiftId = fixture.shiftId,
            )).any { it.doctorId == fixture.doctorOneId && it.availablePlaces > 0 })
            val request = OnsiteAppointmentBookingRequestDto(
                fixture.specialtyId, fixture.date, fixture.shiftId, fixture.doctorOneId, symptoms,
            )
            assertEquals(400, api.bookOnsiteAppointment("$key-invalid", request.copy(date = "invalid")).code())
            val booking = body(api.bookOnsiteAppointment("$key-android-book", request))
            assertEquals("PLANNED", booking.encounterStatus)
            val replay = body(api.bookOnsiteAppointment("$key-android-book", request))
            assertEquals(booking.appointmentId, replay.appointmentId)
            assertTrue(replay.replayed)
            assertEquals(1, body(api.getPatientAppointments()).count { it.appointmentId == booking.appointmentId })
            assertEquals(symptoms, body(api.getPatientAppointmentDetail(booking.appointmentId)).symptoms)
            assertEquals(403, api.getDoctorTimetable(fixture.date, fixture.date).code())
            login(fixture.otherPatientLogin)
            assertTrue(body(api.getPatientAppointments()).isEmpty())
            assertEquals(404, api.getPatientAppointmentDetail(booking.appointmentId).code())
            login(fixture.otherDoctorLogin)
            assertEquals(404, api.getDoctorAppointmentDetail(booking.appointmentId).code())
            assertEquals(404, api.startDoctorEncounter(booking.encounterId, EncounterStartRequestDto()).code())

            login(fixture.doctorLogin)
            val appointments = body(api.getDoctorAppointments())
            assertTrue(appointments.all { it.visitMode == "ONSITE" })
            val detail = body(api.getDoctorAppointmentDetail(booking.appointmentId))
            assertEquals(symptoms, detail.symptoms)
            val shifts = body(api.getDoctorTimetable(fixture.date, fixture.date))
            assertTrue(shifts.isNotEmpty() && shifts.all { it.visitMode == "ONSITE" })
            assertTrue(body(api.getDoctorEncounterWorklist(fixture.date)).items.any { it.encounterId == booking.encounterId })
            assertEquals("IN_PROGRESS", body(api.startDoctorEncounter(booking.encounterId, EncounterStartRequestDto())).status)
            assertNotNull(body(api.getDoctorEncounterDetail(booking.encounterId)).snapshot)
            assertEquals(409, api.completeDoctorEncounter(booking.encounterId, EncounterCompleteRequestDto()).code())
            val clinical = body(api.createDiagnosis(booking.encounterId, "$key-final", DiagnosisRequestDto(
                diagnosisConceptId = fixture.diagnosisConceptId, description = "Chẩn đoán thử Android",
                diagnosisType = "FINAL", isPrimary = true,
            )))
            assertTrue(clinical.diagnoses.any { it.diagnosisType == "FINAL" })
            assertTrue(body(api.getEncounterPrescriptions(booking.encounterId)).isEmpty())
            val invoice = body(api.createExaminationInvoice(booking.encounterId, "$key-invoice"))
            assertEquals(invoice.id, body(api.createExaminationInvoice(booking.encounterId, "$key-invoice")).id)
            assertEquals(1, invoice.lines.count { it.lineType == "EXAMINATION" })
            val issued = body(api.issueExaminationInvoice(booking.encounterId, invoice.id, "$key-issue",
                IssueInvoiceRequestDto(requireNotNull(invoice.version))))
            assertEquals("ISSUED", issued.status)
            assertEquals(BigDecimal("500000"), BigDecimal(requireNotNull(issued.totalAmount)).stripTrailingZeros().setScale(0))
            assertEquals(409, api.completeDoctorEncounter(booking.encounterId, EncounterCompleteRequestDto()).code())

            // CASH is a fixture action through the cashier HTTP API, not a new Android feature.
            fun collectCash(): Int {
                val requestCash = Request.Builder()
                    .url("${BuildConfig.API_BASE_URL}api/cashier/invoices/${invoice.id}/cash-payments")
                    .header("Authorization", "Bearer ${storage.getToken()}")
                    .header("Idempotency-Key", "$key-cash")
                    .post("{\"amount\":500000}".toRequestBody("application/json".toMediaType())).build()
                return OkHttpClient().newCall(requestCash).execute().use { it.code }
            }
            assertEquals(403, collectCash())
            login(fixture.otherDoctorLogin)
            assertEquals(200, collectCash())
            assertEquals(200, collectCash())
            login(fixture.doctorLogin)
            assertEquals("COMPLETED", body(api.completeDoctorEncounter(booking.encounterId, EncounterCompleteRequestDto())).status)
            assertTrue(body(api.completeDoctorEncounter(booking.encounterId, EncounterCompleteRequestDto())).replayed)
            assertEquals("COMPLETED", body(api.getDoctorAppointmentDetail(booking.appointmentId)).appointmentStatus)
            assertEquals(invoice.id, body(api.getEncounterInvoices(booking.encounterId)).single().id)

            // Render the actual HTTP results, including the preserved previsit symptoms.
            val state = mutableStateOf(DoctorAppointmentsUiState(
                appointmentsLoading = false, appointments = appointments,
                selectedAppointmentId = booking.appointmentId, detail = detail,
            ))
            compose.setContent {
                SuncareClinicTheme {
                    DoctorAppointmentsScreen(state.value, PaddingValues(),
                        onSelectSection = {}, onRefresh = {}, onSelectStatusFilter = {},
                        onOpenAppointmentDetail = {}, onRetryAppointmentDetail = {},
                        onCloseAppointmentDetail = {}, onSelectTimetableRange = {})
                }
            }
            compose.onNodeWithText(symptoms).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Khám trực tuyến").assertDoesNotExist()
            compose.runOnIdle {
                state.value = DoctorAppointmentsUiState(
                    section = DoctorScheduleSection.Timetable, appointmentsLoading = false,
                    timetableLoaded = true, timetableFrom = fixture.date, timetableTo = fixture.date,
                    shifts = shifts,
                )
            }
            compose.onNodeWithText("Khám trực tiếp").assertIsDisplayed()
        } finally { storage.clearToken() }
    }

    private data class Fixture(
        val patientLogin: String, val otherPatientLogin: String,
        val doctorLogin: String, val otherDoctorLogin: String, val password: String,
        val keyPrefix: String, val specialtyId: Long, val shiftId: Long,
        val doctorOneId: Long, val diagnosisConceptId: Long, val date: String,
    )
}
