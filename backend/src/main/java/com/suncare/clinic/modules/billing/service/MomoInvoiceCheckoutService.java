package com.suncare.clinic.modules.billing.service;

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
        Request request = transaction.execute(status -> prepare(invoiceId));
        if (request.payUrl() != null) {
            return response(request);
        }
        // Retries after a timeout use the same MoMo order and request identifiers.
        var checkout = momo.createCheckout(request.orderId(), request.key(), request.amount());
        Request saved = transaction.execute(status -> {
            Request current = prepare(invoiceId);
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

    private Request prepare(long invoiceId) {
        var source = payments.source(invoiceId);
        if (source == null || source.holdId() != null || source.encounterId() == null || source.appointmentId() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INVOICE_NOT_FOUND", "Không tìm thấy hóa đơn.");
        }
        payments.lockSource(source);
        invoices.lockClinicalOrders(invoiceId);
        invoices.lockInvoice(source.encounterId(), invoiceId);
        var invoice = invoices.detail(source.encounterId(), invoiceId, false);
        if (invoice == null || !"ISSUED".equals(invoice.status())) {
            throw conflict("INVOICE_NOT_ISSUED", "Chỉ thu tiền cho hóa đơn đã phát hành.");
        }
        var lines = payments.balances(invoiceId);
        if (!CashPaymentService.payableOrders(source.encounterId(), lines, payments.orderLines(invoiceId))) {
            throw conflict("CLINICAL_ORDER_NOT_PAYABLE", "Chỉ định không còn hợp lệ để thu tiền.");
        }
        BigDecimal outstanding = lines.stream().map(LineBalance::outstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (outstanding.signum() == 0) {
            throw conflict("INVOICE_NO_BALANCE", "Hóa đơn không còn khoản cần thanh toán.");
        }
        Request existing = requests.unresolved(invoiceId);
        if (existing != null) {
            if (existing.expired() || outstanding.compareTo(BigDecimal.valueOf(existing.amount())) != 0) {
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

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    public record CheckoutResponse(String requestKey, long amount, Instant expiresAt, String payUrl, String qrCodeData) {}
}
