package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.dto.IssueInvoiceRequest;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.clinical.dto.CreateClinicalOrderRequest;
import com.suncare.clinic.modules.clinical.repository.ClinicalOrderRepository;
import com.suncare.clinic.modules.clinical.repository.ClinicalServiceRepository;
import com.suncare.clinic.modules.clinical.service.ClinicalOrderService;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class OnsiteInvoiceOrderTests {
    private final EncounterRepository encounters = mock(EncounterRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final CashPaymentRepository payments = mock(CashPaymentRepository.class);
    private final ClinicalOrderRepository orders = mock(ClinicalOrderRepository.class);
    private final ClinicalServiceRepository catalog = mock(ClinicalServiceRepository.class);
    private final CurrentAccountResponse doctor = new CurrentAccountResponse(
            1, "doctor", "STAFF", null, 2L, List.of("DOCTOR"), List.of());

    private void remoteEncounter() {
        when(encounters.appointmentId(10)).thenReturn(20L);
        when(encounters.lockAppointment(20, 2)).thenReturn(
                new EncounterRepository.Appointment(30, "BOOKED", "ONLINE"));
    }

    @Test void invoiceReadWriteAndReplayRejectRemoteEncounterBeforeAccessingInvoices() {
        remoteEncounter();
        var service = new InvoiceService(invoices, encounters, payments, mock(MomoInvoiceCheckoutService.class), mock(SepayService.class), "Test clinic", "Fictional address");
        for (Executable action : List.<Executable>of(
                () -> service.list(doctor, 10),
                () -> service.summary(doctor, 10),
                () -> service.printDetail(doctor, 10, 40),
                () -> service.create(doctor, 10, "previous-key"),
                () -> service.issue(doctor, 10, 40, "previous-key", new IssueInvoiceRequest("AAAAAAAAAAA=")))) {
            assertEquals("ONSITE_INVOICE_ONLY", assertThrows(ApiException.class, action).getCode());
        }
        verifyNoInteractions(invoices, payments);
    }

    @Test void clinicalOrderCreationRejectsRemoteEncounterBeforeCommandReplay() {
        remoteEncounter();
        var service = new ClinicalOrderService(orders, catalog, encounters, invoices, "Test clinic", "Fictional address");
        assertEquals("ENCOUNTER_NOT_FOUND", assertThrows(ApiException.class, () -> service.create(
                doctor, 10, "previous-key", new CreateClinicalOrderRequest(3L, 4L, null, ""))).getCode());
        verifyNoInteractions(invoices, orders, catalog);
    }

    @Test void clinicalOrderReadAndOptionsRejectRemoteEncounter() {
        remoteEncounter();
        var service = new ClinicalOrderService(orders, catalog, encounters, invoices, "Test clinic", "Fictional address");
        assertEquals("ENCOUNTER_NOT_FOUND", assertThrows(ApiException.class, () -> service.list(doctor, 10)).getCode());
        assertEquals("ENCOUNTER_NOT_FOUND", assertThrows(ApiException.class, () -> service.options(doctor, 10, "")).getCode());
        verifyNoInteractions(orders, catalog, invoices);
    }
}
