package com.suncare.clinic.modules.reporting.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.reporting.dto.AdminDashboardResponse;
import com.suncare.clinic.modules.reporting.repository.AdminDashboardRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminDashboardService {
    private final AdminDashboardRepository repository;
    public AdminDashboardService(AdminDashboardRepository repository) { this.repository = repository; }

    @Transactional(readOnly = true)
    public AdminDashboardResponse get(CurrentAccountResponse account, String from, String to) {
        if (account == null || !account.roles().contains("SYSTEM_ADMIN")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_DASHBOARD_FORBIDDEN", "Chỉ quản trị viên được xem Dashboard.");
        }
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Saigon"));
        LocalDate start, end;
        try {
            if ((from == null) != (to == null)) throw new IllegalArgumentException();
            start = from == null ? today.minusDays(6) : LocalDate.parse(from);
            end = to == null ? today : LocalDate.parse(to);
            if (start.isAfter(end) || ChronoUnit.DAYS.between(start, end) > 92
                    || start.isBefore(LocalDate.of(1900, 1, 1)) || end.isAfter(LocalDate.of(9998, 12, 31))) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DASHBOARD_RANGE", "Chọn đủ ngày bắt đầu, kết thúc và khoảng tối đa 93 ngày.");
        }
        return repository.read(start, end, today);
    }
}
