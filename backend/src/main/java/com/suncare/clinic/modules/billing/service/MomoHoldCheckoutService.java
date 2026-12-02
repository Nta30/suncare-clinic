package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingHoldRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.HoldInvoice;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.HoldSource;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.Request;
import com.suncare.clinic.modules.billing.service.MomoInvoiceCheckoutService.CheckoutResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MomoHoldCheckoutService {
    private final TransactionTemplate transaction;
    private final OnlineBookingHoldRepository holds;
    private final MomoPaymentRequestRepository requests;
    private final MomoSandboxClient momo;
    private final MomoVerifiedEventService events;
    private final MomoDemoMode demoMode;

    public MomoHoldCheckoutService(TransactionTemplate transaction, OnlineBookingHoldRepository holds,
            MomoPaymentRequestRepository requests, MomoSandboxClient momo, MomoVerifiedEventService events,
            MomoDemoMode demoMode) {
        this.transaction = transaction;
        this.holds = holds;
        this.requests = requests;
        this.momo = momo;
        this.events = events;
        this.demoMode = demoMode;
    }

    public CheckoutResponse create(CurrentAccountResponse account, String holdCode) {
        if (account == null || !"PATIENT".equals(account.accountType()) || account.patientId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_REQUIRED", "Chỉ bệnh nhân được thanh toán giữ chỗ.");
        }
        HoldSource hold = requests.holdSource(holdCode, account.patientId());
        if (hold == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ONLINE_HOLD_NOT_FOUND", "Không tìm thấy lượt giữ chỗ.");
        }

        boolean demo = demoMode.available();
        Request request = transaction.execute(status -> prepare(hold, demo));
        if (demo) {
            return response(request);
        }
        if (request.payUrl() != null) {
            return response(request);
        }
        var checkout = momo.createCheckout(request.orderId(), request.key(), request.amount());
        Request saved = transaction.execute(status -> {
            HoldInvoice invoice = lockActiveHold(hold);
            var current = requests.unresolved(invoice.id());
            if (current == null || current.expired() || !current.key().equals(request.key())) {
                throw unavailable();
            }
            requests.publishCheckout(request.key(), checkout.payUrl(), checkout.qrCodeData());
            var published = requests.unresolved(invoice.id());
            if (published == null || published.expired() || published.payUrl() == null) {
                throw unavailable();
            }
            return published;
        });
        return response(saved);
    }

    public void confirmDemo(String key) {
        if (!demoMode.available() || !key.matches("DEMO-[0-9a-f-]{36}")) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DEMO_CHECKOUT_NOT_FOUND", "Không tìm thấy mã thanh toán thử.");
        }
        transaction.executeWithoutResult(status -> {
            var target = requests.demoTarget(key);
            if (target == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "DEMO_CHECKOUT_NOT_FOUND", "Không tìm thấy mã thanh toán thử.");
            }
            holds.lockSlot(target.hold().slotId());
            target = requests.demoTarget(key);
            if ("SUCCEEDED".equals(target.status())) return;
            lockActiveHold(target.hold());
            events.process("DEMO", target.requestId(), key, "0", key.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            if (!"SUCCEEDED".equals(requests.status(target.requestId()))) throw unavailable();
        });
    }

    private Request prepare(HoldSource hold, boolean demo) {
        HoldInvoice invoice = lockActiveHold(hold);
        Request previous = requests.unresolved(invoice.id());
        if (previous != null) {
            if (previous.expired() || previous.key().startsWith("DEMO-") != demo) {
                throw unavailable();
            }
            return previous;
        }
        if (requests.hasRequest(invoice.id())) {
            throw new ApiException(HttpStatus.CONFLICT, "MOMO_RECONCILIATION_REQUIRED",
                    "Yêu cầu MoMo trước đó cần được đối soát.");
        }
        if (!demo) {
            momo.requireConfiguration();
            momo.validateAmount(invoice.amount());
        }
        Request created = demo ? requests.insertForHold(invoice, "DEMO-") : requests.insertForHold(invoice);
        if (created == null || created.expired()) {
            throw unavailable();
        }
        return created;
    }

    private HoldInvoice lockActiveHold(HoldSource hold) {
        holds.lockSlot(hold.slotId());
        HoldInvoice invoice = requests.activeHoldInvoice(hold);
        if (invoice == null) {
            throw unavailable();
        }
        return invoice;
    }

    private static CheckoutResponse response(Request request) {
        return new CheckoutResponse(request.key(), request.amount(), request.expiresAt(), request.payUrl(),
                request.qrCodeData());
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.CONFLICT, "ONLINE_HOLD_UNAVAILABLE", "Lượt giữ chỗ đã hết hạn hoặc không còn khả dụng.");
    }
}
