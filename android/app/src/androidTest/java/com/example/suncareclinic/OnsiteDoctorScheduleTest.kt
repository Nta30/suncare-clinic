package com.example.suncareclinic

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.suncareclinic.ui.screens.appointment.DoctorAppointmentsScreen
import com.example.suncareclinic.ui.screens.appointment.DoctorAppointmentsUiState
import com.example.suncareclinic.ui.screens.appointment.DoctorScheduleSection
import com.example.suncareclinic.ui.theme.SuncareClinicTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OnsiteDoctorScheduleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyAppointmentsCanOpenPublishedTimetableWithoutOnlineFilter() {
        var selected: DoctorScheduleSection? = null
        render(DoctorAppointmentsUiState(appointmentsLoading = false), onSection = { selected = it })
        compose.onNodeWithText("Chưa có lịch hẹn nào được giao").assertIsDisplayed()
        compose.onNodeWithText("Khám trực tuyến").assertDoesNotExist()
        compose.onNodeWithText("Xem lịch trực công bố").performClick()
        compose.runOnIdle { assertEquals(DoctorScheduleSection.Timetable, selected) }
    }

    @Test
    fun failedAppointmentsKeepRetryAction() {
        var retries = 0
        render(
            DoctorAppointmentsUiState(appointmentsLoading = false, appointmentsError = "Mất kết nối thử nghiệm"),
            onRefresh = { retries++ },
        )
        compose.onNodeWithText("Không tải được danh sách lịch hẹn").assertIsDisplayed()
        compose.onNodeWithText("Mất kết nối thử nghiệm").assertIsDisplayed()
        compose.onNodeWithText("Thử lại").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    private fun render(
        state: DoctorAppointmentsUiState,
        onSection: (DoctorScheduleSection) -> Unit = {},
        onRefresh: () -> Unit = {},
    ) {
        compose.setContent {
            SuncareClinicTheme {
                DoctorAppointmentsScreen(
                    state = state,
                    contentPadding = PaddingValues(),
                    onSelectSection = onSection,
                    onRefresh = onRefresh,
                    onSelectStatusFilter = {},
                    onOpenAppointmentDetail = {},
                    onRetryAppointmentDetail = {},
                    onCloseAppointmentDetail = {},
                    onSelectTimetableRange = {},
                )
            }
        }
    }
}
