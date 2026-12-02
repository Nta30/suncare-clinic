package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingConfirmationRepository;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.billing.repository.MomoSettlementRepository;
import com.suncare.clinic.modules.billing.repository.MomoSettlementRepository.Event;
import java.math.BigDecimal;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MomoSettlementService {
    private static final Set<String> TERMINAL_QUERY_FAILURES = Set.of(
            "1001", "1002", "1003", "1004", "1005", "1006", "1007", "1017", "1026", "4001", "4002", "4100");
    private final CashPaymentRepository payments;
    private final InvoiceRepository invoices;
    private final MomoSettlementRepository settlement;
    private final OnlineBookingConfirmationRepository online;

    public MomoSettlementService(CashPaymentRepository payments, InvoiceRepository invoices,
                                 MomoSettlementRepository settlement, OnlineBookingConfirmationRepository online) {
        this.payments = payments;
        this.invoices = invoices;
        this.settlement = settlement;
        this.online = online;
    }

    @Transactional
    public void apply(String eventKey) {
        Event event = settlement.event(eventKey);
        if (event == null || !Set.of("RECEIVED", "REVIEW").contains(event.status())) {
            return;
        }
        if (!"0".equals(event.result())) {
            if (eventKey.startsWith("MOMO:QUERY:") && TERMINAL_QUERY_FAILURES.contains(event.result())) {
                settlement.markFailed(event.requestId());
            }
            settlement.finish(event.id(), "APPLIED");
            return;
        }
        var source = payments.source(event.invoiceId());
        if (source != null && source.holdId() != null) {
            applyOnline(event, source.holdId());
            return;
        }
        if ("REVIEW".equals(event.status())) return;
        if (source == null || source.encounterId() == null || source.appointmentId() == null) {
            settlement.finish(event.id(), "REVIEW");
            return;
        }
        payments.lockSource(source);
        invoices.lockClinicalOrders(event.invoiceId());
        invoices.lockInvoice(source.encounterId(), event.invoiceId());
        if (alreadyRecorded(event)) return;

        long paymentId = settlement.insertPayment(event);
        BigDecimal remaining = allocate(event, source.encounterId(), paymentId);
        if (remaining.signum() > 0) {
            settlement.requestOverpaymentRefund(paymentId, remaining);
        }
        complete(event, paymentId);
    }

    private void applyOnline(Event event, long holdId) {
        online.lockHold(holdId);
        Long lineId = online.lockPayableLine(event.invoiceId(), holdId, event.amount());
        if (alreadyRecorded(event)) return;
        if (!"RECEIVED".equals(event.status()) || lineId == null || !online.confirm(holdId, event.id())) {
            if (event.reference() != null && event.reference().startsWith("DEMO-")) {
                throw new ApiException(HttpStatus.CONFLICT, "DEMO_HOLD_UNAVAILABLE",
                        "Lượt giữ chỗ thử đã hết hạn hoặc không còn khả dụng.");
            }
            if (online.expire(holdId)) {
                long paymentId = settlement.insertPayment(event);
                settlement.requestLatePaymentRefund(paymentId, event.amount());
                complete(event, paymentId);
            } else {
                settlement.finish(event.id(), "REVIEW");
            }
            return;
        }
        long appointmentId = online.book(holdId);
        long paymentId = settlement.insertPayment(event);
        payments.allocate(paymentId, lineId, event.amount());
        settlement.audit("ONLINE_APPOINTMENT_BOOKED", "Appointment", appointmentId);
        complete(event, paymentId);
    }

    private boolean alreadyRecorded(Event event) {
        invoices.lockCommand("MOMO_PAYMENT", event.reference());
        Long previous = settlement.paymentRequestForTransaction(event.reference());
        if (previous == null) return false;
        settlement.finish(event.id(), previous == event.requestId() ? "APPLIED" : "REVIEW");
        return true;
    }

    private void complete(Event event, long paymentId) {
        settlement.audit("MOMO_PAYMENT_CONFIRMED", "Payment", paymentId);
        settlement.markSucceeded(event.requestId());
        settlement.finish(event.id(), "APPLIED");
    }

    private BigDecimal allocate(Event event, long encounterId, long paymentId) {
        var invoice = invoices.detail(encounterId, event.invoiceId(), false);
        BigDecimal remaining = event.amount();
        if (invoice == null || !"ISSUED".equals(invoice.status())) {
            return remaining;
        }
        var lines = payments.balances(event.invoiceId());
        var orders = payments.orderLines(event.invoiceId());
        var fullyPaidLines = new HashSet<Long>();
        for (var line : lines) {
            if (line.outstanding().signum() <= 0
                    || !CashPaymentService.payableOrders(encounterId, List.of(line), orders)) {
                continue;
            }
            BigDecimal allocated = remaining.min(line.outstanding());
            payments.allocate(paymentId, line.lineId(), allocated);
            if (allocated.compareTo(line.outstanding()) == 0) {
                fullyPaidLines.add(line.lineId());
            }
            remaining = remaining.subtract(allocated);
            if (remaining.signum() == 0) {
                break;
            }
        }
        var ready = orders.stream().filter(order -> fullyPaidLines.contains(order.lineId())).toList();
        if (!ready.isEmpty()) {
            int days = payments.validityDays();
            for (var order : ready) {
                payments.ready(order.orderId(), paymentId, days);
            }
        }
        return remaining;
    }
}
