package com.suncare.clinic.modules.appointment.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingStatusResponse;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingStatusRepository;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingStatusRepository.Snapshot;
import com.suncare.clinic.modules.billing.service.MomoReconciliationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class OnlineBookingStatusService {
    private final OnlineBookingStatusRepository bookings;
    private final MomoReconciliationService momo;

    public OnlineBookingStatusService(OnlineBookingStatusRepository bookings, MomoReconciliationService momo) {
        this.bookings = bookings;
        this.momo = momo;
    }

    public OnlineBookingStatusResponse status(CurrentAccountResponse account, String holdCode) {
        return owned(account, holdCode).status();
    }

    public OnlineBookingStatusResponse reconcile(CurrentAccountResponse account, String holdCode) {
        var current = owned(account, holdCode);
        momo.reconcileHoldInvoice(current.invoiceId());
        return owned(account, holdCode).status();
    }

    private Snapshot owned(CurrentAccountResponse account, String holdCode) {
        if (account == null || !"PATIENT".equals(account.accountType()) || account.patientId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_REQUIRED", "Chỉ bệnh nhân được kiểm tra lượt giữ chỗ.");
        }
        Snapshot snapshot = holdCode.length() <= 40 ? bookings.find(account.patientId(), holdCode) : null;
        if (snapshot == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ONLINE_HOLD_NOT_FOUND", "Không tìm thấy lượt giữ chỗ.");
        }
        return snapshot;
    }
}
