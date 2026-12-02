package com.suncare.clinic.modules.appointment.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingHoldRequest;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingHoldResponse;
import com.suncare.clinic.modules.appointment.repository.OnlineAppointmentSearchRepository;
import com.suncare.clinic.modules.appointment.repository.OnlineAppointmentSearchRepository.Candidate;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingHoldRepository;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingHoldRepository.Existing;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnlineBookingHoldService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Saigon");
    private final OnlineBookingHoldRepository holds;
    private final OnlineAppointmentSearchRepository slots;
    private final OnlineAppointmentSearchService search;
    private final String facilityName;
    private final String facilityAddress;

    public OnlineBookingHoldService(OnlineBookingHoldRepository holds, OnlineAppointmentSearchRepository slots,
            OnlineAppointmentSearchService search, @Value("${suncare.billing.facility-name:}") String facilityName,
            @Value("${suncare.billing.facility-address:}") String facilityAddress) {
        this.holds = holds;
        this.slots = slots;
        this.search = search;
        this.facilityName = facilityName.strip();
        this.facilityAddress = facilityAddress.strip();
    }

    @Transactional
    public OnlineBookingHoldResponse hold(CurrentAccountResponse account, String key, OnlineBookingHoldRequest request) {
        if (account == null || !"PATIENT".equals(account.accountType()) || account.patientId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_REQUIRED", "Chỉ bệnh nhân được giữ chỗ.");
        }
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,100}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Khóa yêu cầu không hợp lệ.");
        }
        if ((request.slotId() == null) == (request.startsAt() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SLOT_SELECTION",
                    "Hãy chọn một slot cụ thể hoặc một giờ khám để hệ thống tự phân bác sĩ.");
        }
        long patientId = account.patientId();
        holds.lock("key:" + key.toLowerCase(Locale.ROOT));
        Existing existing = holds.find(key);
        if (existing != null) {
            return replay(existing, patientId, request);
        }
        holds.lock("patient:" + patientId);
        if (holds.hasActiveHold(patientId)) {
            throw conflict("ONLINE_HOLD_ACTIVE", "Bạn đang có yêu cầu giữ chỗ còn hiệu lực.");
        }
        search.validateCriteria(request.specialtyId(), request.date(), request.shiftId());
        if (facilityName.isBlank() || facilityName.length() > 200
                || facilityAddress.isBlank() || facilityAddress.length() > 500) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "FACILITY_NOT_CONFIGURED",
                    "Chưa cấu hình đầy đủ thông tin cơ sở lập hóa đơn.");
        }

        // Serialize selection for the specialty and day, including automatic allocation.
        holds.lock("scope:" + request.specialtyId() + ":" + request.date());
        Candidate chosen = select(request);
        holds.lockSlot(chosen.slot().slotId());
        Candidate current = candidates(request).stream()
                .filter(candidate -> candidate.slot().slotId() == chosen.slot().slotId())
                .findFirst().orElseThrow(this::unavailable);
        holds.expireReservation(current.slot().slotId());
        Long requestedDoctor = request.slotId() == null ? null : current.slot().doctorId();
        long holdId = holds.insertHold(patientId, current, requestedDoctor, key);
        holds.reserveAndInvoice(holdId, current, facilityName, facilityAddress);
        holds.audit(account.accountId(), holdId);
        return holds.find(key).response();
    }

    private Candidate select(OnlineBookingHoldRequest request) {
        var candidates = candidates(request);
        if (request.slotId() != null) {
            return candidates.stream().filter(candidate -> candidate.slot().slotId() == request.slotId())
                    .findFirst().orElseThrow(this::unavailable);
        }
        var from = request.date().atStartOfDay(BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        var to = request.date().plusDays(1).atStartOfDay(BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        var booked = holds.bookedByDoctor(from, to);
        return candidates.stream().filter(candidate -> candidate.slot().startsAt().equals(request.startsAt()))
                .min(Comparator.comparingLong((Candidate candidate) -> booked.getOrDefault(candidate.slot().doctorId(), 0L))
                        .thenComparing(Candidate::doctorCode).thenComparingLong(candidate -> candidate.slot().slotId()))
                .orElseThrow(this::unavailable);
    }

    private java.util.List<Candidate> candidates(OnlineBookingHoldRequest request) {
        return slots.candidates(request.specialtyId(), request.date(), request.shiftId(), null);
    }

    private OnlineBookingHoldResponse replay(Existing existing, long patientId, OnlineBookingHoldRequest request) {
        boolean sameSelection = request.slotId() == null
                ? existing.requestedDoctorId() == null && existing.startsAt().toInstant(ZoneOffset.UTC).equals(request.startsAt())
                : existing.requestedDoctorId() != null && existing.response().slotId() == request.slotId();
        if (existing.patientId() != patientId || existing.specialtyId() != request.specialtyId()
                || existing.shiftId() != request.shiftId() || !existing.date().equals(request.date()) || !sameSelection) {
            throw conflict("IDEMPOTENCY_CONFLICT", "Khóa yêu cầu đã dùng cho giao dịch khác.");
        }
        return existing.response();
    }

    private ApiException unavailable() {
        return conflict("ONLINE_SLOT_UNAVAILABLE", "Khung giờ không còn khả dụng. Hãy tải lại lịch khám.");
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
