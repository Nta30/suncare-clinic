package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.ReconciliationTarget;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class MomoReconciliationService {
    private static final Set<Integer> PENDING_CODES = Set.of(1000, 7000, 7002, 9000);
    private final MomoPaymentRequestRepository requests;
    private final MomoSandboxClient momo;
    private final MomoVerifiedEventService events;

    public MomoReconciliationService(MomoPaymentRequestRepository requests, MomoSandboxClient momo,
                                     MomoVerifiedEventService events) {
        this.requests = requests;
        this.momo = momo;
        this.events = events;
    }

    public Result reconcile(long invoiceId) {
        var targets = requests.forInvoice(invoiceId);
        if (targets.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MOMO_REQUEST_NOT_FOUND",
                    "Hóa đơn chưa có yêu cầu thanh toán MoMo.");
        }
        Result latest = null;
        for (var target : targets) latest = reconcile(target);
        return latest;
    }

    private Result reconcile(ReconciliationTarget target) {
        if ("SUCCEEDED".equals(target.status())) {
            return new Result(target.requestKey(), "SUCCEEDED");
        }

        var result = momo.query(target.orderId(), target.amount());
        if (result.amount() == null || result.amount().signum() <= 0)
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MOMO_QUERY_UNAVAILABLE", "Đối soát chưa có số tiền xác minh hợp lệ.");
        String fingerprint = target.orderId() + ":" + result.amount().toPlainString()
                + ":" + result.transactionRef() + ":" + result.resultCode() + ":" + result.responseTime();
        events.process("QUERY", new MomoVerifiedEventService.Observation(target.id(), target.orderId(), target.requestKey(),
                result.transactionRef(), Integer.toString(result.resultCode()), result.amount(), result.responseTime(),
                result.amount().compareTo(target.amount()) == 0), fingerprint.getBytes(StandardCharsets.UTF_8));
        String savedStatus = requests.status(target.id());
        String outcome = switch (savedStatus) {
            case "SUCCEEDED", "FAILED" -> savedStatus;
            default -> PENDING_CODES.contains(result.resultCode()) ? "PENDING" : "UNKNOWN";
        };
        return new Result(target.requestKey(), outcome);
    }

    public record Result(String requestKey, String status) {}
}
