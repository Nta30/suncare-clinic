package com.suncare.clinic.modules.encounter.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.encounter.repository.AllergenRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterHistoryRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class EncounterOnsiteTests {
    private final EncounterRepository repository = mock(EncounterRepository.class);
    private final EncounterService service = new EncounterService(repository);
    private final CurrentAccountResponse doctor = new CurrentAccountResponse(
            1, "doctor", "STAFF", null, 2L, List.of("DOCTOR"), List.of());

    private void assigned(String mode) {
        when(repository.activeDoctor(1, 2)).thenReturn(true);
        when(repository.appointmentId(10)).thenReturn(20L);
        when(repository.lockAppointment(20, 2)).thenReturn(
                new EncounterRepository.Appointment(30, "BOOKED", mode));
    }

    @Test void rejectsRemoteStartBeforeCreatingSnapshot() {
        assigned("ONLINE");
        assertEquals("ENCOUNTER_MODE_NOT_SUPPORTED",
                assertThrows(ApiException.class, () -> service.start(doctor, 10)).getCode());
        verify(repository, never()).lockPatient(anyLong());
        verify(repository, never()).start(anyLong(), anyLong());
    }

    @Test void rejectsRemoteCompletionBeforeFinancialChecks() {
        assigned("ONLINE");
        assertEquals("ENCOUNTER_MODE_NOT_SUPPORTED",
                assertThrows(ApiException.class, () -> service.complete(doctor, 10)).getCode());
        verify(repository, never()).billingSettled(anyLong());
        verify(repository, never()).complete(anyLong(), anyLong(), anyLong());
    }

    @Test void revokedDoctorCannotStartOrComplete() {
        assertThrows(AccessDeniedException.class, () -> service.start(doctor, 10));
        assertThrows(AccessDeniedException.class, () -> service.complete(doctor, 10));
        verify(repository, never()).appointmentId(anyLong());
    }

    @Test void anotherDoctorsEncounterIsNotFound() {
        when(repository.activeDoctor(1, 2)).thenReturn(true);
        when(repository.appointmentId(10)).thenReturn(20L);
        assertEquals("ENCOUNTER_NOT_FOUND",
                assertThrows(ApiException.class, () -> service.start(doctor, 10)).getCode());
        assertEquals("ENCOUNTER_NOT_FOUND",
                assertThrows(ApiException.class, () -> service.complete(doctor, 10)).getCode());
        verify(repository, never()).lockStatus(anyLong());
    }

    @Test void remoteWorklistParameterIsRejectedRatherThanIgnored() {
        var histories = mock(EncounterHistoryRepository.class);
        var historyService = new EncounterHistoryService(repository, histories, mock(AllergenRepository.class));
        when(repository.activeDoctor(1, 2)).thenReturn(true);
        assertEquals("INVALID_VISIT_MODE", assertThrows(ApiException.class, () -> historyService.worklist(
                doctor, LocalDate.of(2026, 12, 4), "ALL", "", 1, 10, "ONLINE")).getCode());
        verifyNoInteractions(histories);
    }
}
