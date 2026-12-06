package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.dto.InvoicePrintResponse.PaymentGuidance;
import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.dto.InvoiceBalanceResponse.LineBalance;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.Request;
import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MomoInvoiceCheckoutService {
    private final TransactionTemplate transaction;
    private final CashPaymentRepository payments;
    private final InvoiceRepository invoices;
    private final MomoPaymentRequestRepository requests;
    private final MomoSandboxClient momo;

    public MomoInvoiceCheckoutService(TransactionTemplate transaction, CashPaymentRepository payments,
            InvoiceRepository invoices, MomoPaymentRequestRepository requests, MomoSandboxClient momo) {
        this.transaction = transaction;
        this.payments = payments;
        this.invoices = invoices;
        this.requests = requests;
        this.momo = momo;
    }

    public CheckoutResponse create(long invoiceId) {
        return create(invoiceId, null, null);
    }

    public CheckoutResponse createForDoctor(CurrentAccountResponse account,
                                            long encounterId, long invoiceId) {
        if (account.staffId() == null || !account.roles().contains("DOCTOR")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "DOCTOR_REQUIRED", "Chỉ bác sĩ phụ trách được chuẩn bị QR.");
        }
        return create(invoiceId, encounterId, account.staffId());
    }

    private CheckoutResponse create(long invoiceId, Long encounterId, Long doctorId) {
        Request request = transaction.execute(status -> prepare(invoiceId, encounterId, doctorId));
        if (request.payUrl() != null) {
            return response(request);
        }
        // Retries after a timeout use the same MoMo order and request identifiers.
        var checkout = momo.createCheckout(request.orderId(), request.key(), request.amount());
        Request saved = transaction.execute(status -> {
            Request current = prepare(invoiceId, encounterId, doctorId);
            if (!request.key().equals(current.key())) {
                throw conflict("MOMO_RECONCILIATION_REQUIRED", "Yêu cầu MoMo cần được đối soát.");
            }
            requests.publishCheckout(request.key(), checkout.payUrl(), checkout.qrCodeData());
            return requests.unresolved(invoiceId);
        });
        if (saved == null || !request.key().equals(saved.key()) || saved.expired() || saved.payUrl() == null) {
            throw conflict("MOMO_RECONCILIATION_REQUIRED", "Yêu cầu MoMo cần được đối soát.");
        }
        return response(saved);
    }

    private CashPaymentRepository.Source lockInvoice(long invoiceId) {
        var source = payments.source(invoiceId);
        if (source == null || source.encounterId() == null || source.appointmentId() == null || !requests.isOnsiteInvoice(invoiceId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "Không tìm thấy hóa đơn.");
        }
        payments.lockSource(source);
        invoices.lockClinicalOrders(invoiceId);
        invoices.lockInvoice(source.encounterId(), invoiceId);
        return source;
    }

    private BigDecimal outstanding(long invoiceId, CashPaymentRepository.Source source) {
        if (!requests.isPayableInvoice(invoiceId)) {
            throw conflict("INVOICE_NOT_PAYABLE", "Hóa đơn không còn đủ điều kiện nhận thanh toán.");
        }
        var invoice = invoices.detail(source.encounterId(), invoiceId, false);
        if (invoice == null || !"ISSUED".equals(invoice.status())) {
            throw conflict("INVOICE_NOT_ISSUED", "Chỉ thu tiền cho hóa đơn đã phát hành.");
        }
        var lines = payments.balances(invoiceId);
        if (!CashPaymentService.payableOrders(source.encounterId(), lines, payments.orderLines(invoiceId))) {
            throw conflict("CLINICAL_ORDER_NOT_PAYABLE", "Chỉ định không còn hợp lệ để thu tiền.");
        }
        return lines.stream().map(LineBalance::outstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Request prepare(long invoiceId, Long encounterId, Long doctorId) {
        var source = lockInvoice(invoiceId);
        if (doctorId != null && !requests.isDoctorInvoice(invoiceId, encounterId, doctorId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "Không tìm thấy hóa đơn của lượt khám.");
        }
        BigDecimal outstanding = outstanding(invoiceId, source);
        if (outstanding.signum() == 0) {
            throw conflict("INVOICE_NO_BALANCE", "Hóa đơn không còn khoản cần thanh toán.");
        }
        Request existing = requests.unresolved(invoiceId);
        if (existing != null) {
            if (existing.expired() || existing.key().startsWith("DEMO-")
                    || outstanding.compareTo(BigDecimal.valueOf(existing.amount())) != 0) {
                throw conflict("MOMO_RECONCILIATION_REQUIRED", "Yêu cầu MoMo trước đó cần được đối soát.");
            }
            return existing;
        }
        momo.requireConfiguration();
        if (outstanding.compareTo(BigDecimal.valueOf(50_000_000)) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MOMO_AMOUNT_OUT_OF_RANGE",
                    "MoMo hỗ trợ thanh toán từ 1.000 đến 50.000.000 đồng.");
        }
        long amount = outstanding.longValueExact();
        momo.validateAmount(amount);
        return requests.insert(invoiceId, amount);
    }

    private CheckoutResponse response(Request request) {
        return new CheckoutResponse(request.key(), request.amount(), request.expiresAt(), request.payUrl(),
                request.qrCodeData());
    }

    public PaymentGuidance printPayment(long invoiceId) {
        return transaction.execute(status -> {
            var source = lockInvoice(invoiceId);
            var invoice = invoices.detail(source.encounterId(), invoiceId, false);
            var lines = payments.balances(invoiceId);
            var debt = lines.stream().filter(line -> "ACTIVE".equals(line.status()))
                    .map(LineBalance::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
            String state;
            Request request = null;
            if (!"ISSUED".equals(invoice.status()) || lines.stream().noneMatch(line -> "ACTIVE".equals(line.status()))) state = "NOT_PAYABLE";
            else if (debt.signum() == 0) state = "PAID";
            else if (!requests.isPayableInvoice(invoiceId)
                    || !CashPaymentService.payableOrders(invoiceId, lines, payments.orderLines(invoiceId))) state = "NOT_PAYABLE";
            else {
                request = requests.unresolved(invoiceId);
                if (request == null) state = "MISSING";
                else if (request.expired() || !request.expiresAt().isAfter(Instant.now())) state = "EXPIRED";
                else if (request.key().startsWith("DEMO-") || debt.compareTo(BigDecimal.valueOf(request.amount())) != 0) state = "STALE";
                else if (request.qrCodeData() == null || request.qrCodeData().isBlank()) state = "MISSING";
                else state = "READY";
            }
            return new PaymentGuidance(debt, state,
                    request == null ? null : request.key(), "READY".equals(state) ? request.qrCodeData() : null,
                    request == null ? null : request.expiresAt());
        });
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    public record CheckoutResponse(String requestKey, long amount, Instant expiresAt, String payUrl, String qrCodeData) {}
}
