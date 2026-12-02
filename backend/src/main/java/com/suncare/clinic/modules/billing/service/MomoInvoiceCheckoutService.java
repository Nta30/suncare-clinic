package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.dto.InvoiceBalanceResponse.LineBalance;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.Request;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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
    private final MomoDemoMode demoMode;
    private final MomoVerifiedEventService events;

    public MomoInvoiceCheckoutService(TransactionTemplate transaction, CashPaymentRepository payments,
            InvoiceRepository invoices, MomoPaymentRequestRepository requests, MomoSandboxClient momo,
            MomoDemoMode demoMode, MomoVerifiedEventService events) {
        this.transaction = transaction;
        this.payments = payments;
        this.invoices = invoices;
        this.requests = requests;
        this.momo = momo;
        this.demoMode = demoMode;
        this.events = events;
    }

    public CheckoutResponse create(long invoiceId) {
        boolean demo = demoMode.available();
        Request request = transaction.execute(status -> prepare(invoiceId, demo));
        if (demo || request.payUrl() != null) {
            return response(request);
        }
        // Retries after a timeout use the same MoMo order and request identifiers.
        var checkout = momo.createCheckout(request.orderId(), request.key(), request.amount());
        Request saved = transaction.execute(status -> {
            Request current = prepare(invoiceId, false);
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

    public void confirmDemo(String key) {
        if (!demoMode.available() || key == null || !key.matches("DEMO-[0-9a-f-]{36}")) {
            throw demoNotFound();
        }
        transaction.executeWithoutResult(status -> {
            var target = requests.demoInvoiceTarget(key);
            if (target == null) throw demoNotFound();
            var source = lockInvoice(target.invoiceId());
            String current = requests.demoInvoiceStatus(target.invoiceId(), key);
            if ("SUCCEEDED".equals(current)) return;
            if (!"CREATED".equals(current)) {
                throw conflict("DEMO_QR_UNAVAILABLE", "Mã thanh toán mô phỏng đã hết hạn hoặc không còn hiệu lực.");
            }
            if (outstanding(target.invoiceId(), source).compareTo(target.amount()) != 0) {
                throw conflict("DEMO_INVOICE_BALANCE_CHANGED", "Số tiền cần thu đã thay đổi. Hãy tải lại hóa đơn.");
            }
            events.process("DEMO", target.requestId(), key, "0", key.getBytes(StandardCharsets.US_ASCII));
            if (!"SUCCEEDED".equals(requests.status(target.requestId()))) {
                throw conflict("DEMO_QR_UNAVAILABLE", "Mã thanh toán mô phỏng đã hết hạn hoặc không còn hiệu lực.");
            }
        });
    }

    public MomoReconciliationService.Result demoStatus(long invoiceId, String key) {
        String status = demoMode.available() ? requests.demoInvoiceStatus(invoiceId, key) : null;
        if (status == null) throw demoNotFound();
        return new MomoReconciliationService.Result(key, "CREATED".equals(status) ? "PENDING" : status);
    }

    private CashPaymentRepository.Source lockInvoice(long invoiceId) {
        var source = payments.source(invoiceId);
        if (source == null || source.holdId() != null || source.encounterId() == null || source.appointmentId() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "Không tìm thấy hóa đơn.");
        }
        payments.lockSource(source);
        invoices.lockClinicalOrders(invoiceId);
        invoices.lockInvoice(source.encounterId(), invoiceId);
        return source;
    }

    private BigDecimal outstanding(long invoiceId, CashPaymentRepository.Source source) {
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

    private Request prepare(long invoiceId, boolean demo) {
        BigDecimal outstanding = outstanding(invoiceId, lockInvoice(invoiceId));
        if (outstanding.signum() == 0) {
            throw conflict("INVOICE_NO_BALANCE", "Hóa đơn không còn khoản cần thanh toán.");
        }
        Request existing = requests.unresolved(invoiceId);
        if (existing != null && existing.key().startsWith("DEMO-")
                && (!demo || existing.expired() || outstanding.compareTo(BigDecimal.valueOf(existing.amount())) != 0)) {
            requests.discardDemoRequest(existing.key());
            existing = requests.unresolved(invoiceId);
        }
        if (existing != null) {
            if (existing.expired() || existing.key().startsWith("DEMO-") != demo
                    || outstanding.compareTo(BigDecimal.valueOf(existing.amount())) != 0) {
                throw conflict("MOMO_RECONCILIATION_REQUIRED", "Yêu cầu MoMo trước đó cần được đối soát.");
            }
            return existing;
        }
        if (demo) return requests.insert(invoiceId, outstanding.longValueExact(), true);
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

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    private static ApiException demoNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "DEMO_CHECKOUT_NOT_FOUND", "Không tìm thấy mã thanh toán mô phỏng.");
    }

    public record CheckoutResponse(String requestKey, long amount, Instant expiresAt, String payUrl, String qrCodeData) {}
}
