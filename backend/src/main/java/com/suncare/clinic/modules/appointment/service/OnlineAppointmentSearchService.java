package com.suncare.clinic.modules.appointment.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.appointment.dto.OnlineAppointmentSlotResponse;
import com.suncare.clinic.modules.appointment.repository.OnlineAppointmentSearchRepository;
import com.suncare.clinic.modules.appointment.repository.OnsiteAppointmentSearchRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class OnlineAppointmentSearchService {
    private final OnlineAppointmentSearchRepository online;
    private final OnsiteAppointmentSearchRepository catalog;

    public OnlineAppointmentSearchService(OnlineAppointmentSearchRepository online, OnsiteAppointmentSearchRepository catalog) {
        this.online = online;
        this.catalog = catalog;
    }

    public List<OnlineAppointmentSlotResponse> availability(long specialtyId, LocalDate date, long shiftId, Long doctorId) {
        validateCriteria(specialtyId, date, shiftId);
        if (doctorId != null && doctorId <= 0) {
            throw invalid("INVALID_DOCTOR", "Mã bác sĩ không hợp lệ.");
        }
        return online.availability(specialtyId, date, shiftId, doctorId);
    }

    void validateCriteria(long specialtyId, LocalDate date, long shiftId) {
        if (date.isBefore(LocalDate.now(ZoneId.of("Asia/Saigon"))) || date.getYear() > 9999) {
            throw invalid("INVALID_WORK_DATE", "Ngày tra cứu phải từ hôm nay trở đi và thuộc phạm vi hỗ trợ.");
        }
        if (!catalog.activeSpecialty(specialtyId)) {
            throw invalid("INVALID_SPECIALTY", "Chuyên khoa không còn hoạt động.");
        }
        if (catalog.activeShift(shiftId) == null) {
            throw invalid("INVALID_SHIFT", "Ca khám không còn hoạt động.");
        }
    }

    private ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
