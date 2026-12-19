package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.dto.CashPaymentRequest;
import com.suncare.clinic.modules.billing.dto.CashPaymentResponse;
import com.suncare.clinic.modules.billing.dto.InvoiceBalanceResponse;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.billing.repository.CashierWorkspaceRepository;
import com.suncare.clinic.modules.billing.dto.CashierWorkspaceResponse;
import com.suncare.clinic.modules.billing.dto.CashierInvoiceDetailResponse;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CashPaymentService {
    private final EncounterRepository encounters;
    private final CashPaymentRepository payments;
    private final InvoiceRepository invoices;
    private final CashierWorkspaceRepository workspace;

    public CashPaymentService(CashPaymentRepository payments, InvoiceRepository invoices, CashierWorkspaceRepository workspace, EncounterRepository encounters) {
        this.encounters = encounters;
        this.payments = payments;
        this.invoices = invoices;
        this.workspace = workspace;
    }

    @Transactional(readOnly = true)
    public CashierWorkspaceResponse search(String search, String status, int page, int pageSize) {
        if (search == null || search.length() > 100 || !java.util.List.of("PENDING", "PAID", "ALL").contains(status)
                || page < 1 || !java.util.List.of(10, 20, 50).contains(pageSize))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CASHIER_SEARCH", "Từ khóa tối đa 100 ký tự; kiểm tra bộ lọc và trang.");
        return workspace.search(search.strip().replaceAll("(?U)\\s+", " "), status, page, pageSize);
    }

    @Transactional
    public CashierInvoiceDetailResponse detail(long invoiceId) {
        var source = lock(invoiceId);
        var invoice = invoices.detail(source.encounterId(), invoiceId, false);
        var lines = payments.balances(invoiceId);
        BigDecimal due = lines.stream().map(InvoiceBalanceResponse.LineBalance::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean active = lines.stream().anyMatch(line -> "ACTIVE".equals(line.status()));
        String status = !"ISSUED".equals(invoice.status()) || !active ? "NOT_APPLICABLE" : due.signum() > 0 ? "PENDING" : "PAID";
        boolean canCollect = "PENDING".equals(status) && payableOrders(source.encounterId(),lines,payments.orderLines(invoiceId));
        var patient = workspace.patient(invoice.patientId());
        return new CashierInvoiceDetailResponse(invoice, patient[0], patient[1], due.toBigIntegerExact().toString(), status, canCollect);
    }

    @Transactional
    public java.util.List<InvoiceBalanceResponse> find(String code) {
        if (code == null || !code.strip().matches("[A-Za-z0-9_-]{1,40}"))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INVOICE_CODE", "Nhập mã hóa đơn hợp lệ, tối đa 40 ký tự.");
        Long id = payments.findByCode(code.strip());
        return id == null ? java.util.List.of() : java.util.List.of(balance(id));
    }

    @Transactional
    public InvoiceBalanceResponse balance(long invoiceId) {
        var source = lock(invoiceId);
        var invoice = invoices.detail(source.encounterId(), invoiceId, false);
        if (invoice == null) throw notFound();
        var lines = payments.balances(invoiceId);
        return new InvoiceBalanceResponse(invoice,
                lines.stream().map(InvoiceBalanceResponse.LineBalance::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add), lines);
    }

    @Transactional
    public CashPaymentResponse collect(CurrentAccountResponse actor, long invoiceId, String key, CashPaymentRequest request) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Khóa yêu cầu không hợp lệ.");
        var source = lock(invoiceId);
        invoices.lockCommand("CASH_PAYMENT", key);
        var existing = payments.existing(key);
        if (existing != null) {
            if (existing.invoiceId() != invoiceId || !Long.valueOf(actor.accountId()).equals(existing.actorId())
                    || !"CASH".equals(existing.method()) || existing.amount().compareTo(request.amount()) != 0)
                throw conflict("IDEMPOTENCY_CONFLICT", "Khóa yêu cầu đã dùng cho giao dịch khác.");
            return payments.detail(existing.id(), true);
        }
        var invoice = invoices.detail(source.encounterId(), invoiceId, false);
        if (invoice == null) throw notFound();
        if (!"ISSUED".equals(invoice.status()))
            throw conflict("INVOICE_NOT_ISSUED", "Chỉ thu tiền cho hóa đơn đã phát hành.");
        var lines = payments.balances(invoiceId);
        var orders=payments.orderLines(invoiceId);
        if(!payableOrders(source.encounterId(),lines,orders))
            throw conflict("CLINICAL_ORDER_NOT_PAYABLE","Chỉ định không còn hợp lệ để thu tiền. Hãy tải lại hóa đơn.");
        BigDecimal outstanding = lines.stream().map(InvoiceBalanceResponse.LineBalance::outstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (request.amount().compareTo(outstanding) > 0)
            throw conflict("PAYMENT_EXCEEDS_BALANCE", "Số tiền không khớp khoản thanh toán. Hãy tải lại hóa đơn.");
        if (request.amount().compareTo(outstanding) < 0)
            throw conflict("FULL_PAYMENT_REQUIRED", "Hóa đơn phải được thanh toán toàn bộ. Hãy tải lại hóa đơn.");
        int validity=orders.stream().anyMatch(order->order.unpaid()) ? payments.validityDays() : 10;
        long paymentId = payments.insert(invoiceId, actor.accountId(), key, request.amount());
        BigDecimal remaining = request.amount();
        for (var line : lines) {
            BigDecimal allocated = remaining.min(line.outstanding());
            if (allocated.signum() > 0) payments.allocate(paymentId, line.lineId(), allocated);
            remaining = remaining.subtract(allocated);
            if (remaining.signum() == 0) break;
        }
        if(remaining.signum()!=0) throw conflict("PAYMENT_ALLOCATION_INVALID","Không thể phân bổ đủ tiền vào các dòng hóa đơn.");
        var settled=payments.balances(invoiceId);
        for(var order:orders) {
            if(order.unpaid()) {
                if(settled.stream().noneMatch(line->line.lineId()==order.lineId() && line.outstanding().signum()==0))
                    throw conflict("PAYMENT_ALLOCATION_INVALID","Dòng chỉ định chưa được phân bổ đủ tiền.");
                payments.ready(order.orderId(),paymentId,validity);
            }
        }
        encounters.waitForPaidClinicalOrders(source.encounterId());
        payments.audit(actor.accountId(), paymentId);
        return payments.detail(paymentId, false);
    }

    private CashPaymentRepository.Source lock(long invoiceId) {
        var source = payments.source(invoiceId);
        if (source == null) throw notFound();
        if (source.encounterId() == null || source.appointmentId() == null) throw notFound();
        payments.lockSource(source);
        invoices.lockClinicalOrders(invoiceId);
        invoices.lockInvoice(source.encounterId(), invoiceId);
        return source;
    }

    static boolean payableOrders(long encounterId,java.util.List<InvoiceBalanceResponse.LineBalance> lines,
            java.util.List<CashPaymentRepository.OrderLine> orders) {
        for(var line:lines) {
            if(!"CLS".equals(line.lineType()) || !"ACTIVE".equals(line.status())) continue;
            var order=orders.stream().filter(item->item.lineId()==line.lineId()).findFirst().orElse(null);
            if(order==null || order.encounterId()!=encounterId || !order.serviceMatches()) return false;
            if(line.outstanding().signum()>0) {
                if(!"PENDING_PAYMENT".equals(order.status()) || !order.unpaid()) return false;
            } else if(order.unpaid() || "CANCELLED".equals(order.status())) return false;
        }
        return true;
    }

    private ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "Không tìm thấy hóa đơn.");
    }

    private ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
}
