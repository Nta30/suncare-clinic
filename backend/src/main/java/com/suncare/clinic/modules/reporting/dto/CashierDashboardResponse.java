package com.suncare.clinic.modules.reporting.dto;

import java.time.LocalDate;
import java.util.List;

public record CashierDashboardResponse(LocalDate from,LocalDate to,LocalDate today,long pendingCount,
        long partialCount,String todayReceived,String outstanding,String received,String allocated,
        List<Method> methods,List<Invoice> invoices,List<Receipt> transactions,long transactionCount,int page) {
    public record Method(String method,long count,String received,String allocated) {}
    public record Invoice(long id,String code,String patientName,String amount,String paid,String due) {}
    public record Receipt(long id,String code,long invoiceId,String invoiceCode,String method,String amount,String allocated,String paidAt) {}
}
