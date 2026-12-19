package com.suncare.clinic.modules.reporting.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.reporting.dto.CashierDashboardResponse;
import com.suncare.clinic.modules.reporting.repository.CashierDashboardRepository;
import com.suncare.clinic.common.exception.ApiException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CashierDashboardService {
    private final CashierDashboardRepository repository;
    public CashierDashboardService(CashierDashboardRepository repository) { this.repository=repository; }
    @Transactional(readOnly=true)
    public CashierDashboardResponse get(CurrentAccountResponse account,String from,String to,int page) {
        if(account==null || account.staffId()==null || !account.roles().contains("CASHIER") || !repository.active(account.accountId(),account.staffId()))
            throw new AccessDeniedException("Cần thu ngân đang hoạt động.");
        var today=LocalDate.now(ZoneId.of("Asia/Saigon"));
        LocalDate start,end;
        try {
            if((from==null)!=(to==null)) throw new IllegalArgumentException();
            start=from==null?today:LocalDate.parse(from);end=to==null?today:LocalDate.parse(to);
            if(start.isAfter(end) || ChronoUnit.DAYS.between(start,end)>92 || start.getYear()<1900 || end.getYear()>9998 || page<1 || page>100000)
                throw new IllegalArgumentException();
        } catch(RuntimeException error) {
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_CASHIER_DASHBOARD_RANGE","Chọn đủ ngày hợp lệ, tối đa 93 ngày; trang từ 1 đến 100000.");
        }
        return repository.read(start,end,today,page);
    }
}
