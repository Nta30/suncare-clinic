package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.dto.MomoIpnRequest;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class MomoIpnService {
    private final MomoSandboxClient momo;
    private final MomoPaymentRequestRepository requests;
    private final MomoVerifiedEventService events;

    public MomoIpnService(MomoSandboxClient momo, MomoPaymentRequestRepository requests,
                          MomoVerifiedEventService events) {
        this.momo = momo;
        this.requests = requests;
        this.events = events;
    }

    public void receive(MomoIpnRequest ipn) {
        byte[] verifiedSignature = momo.verifyIpn(ipn);
        var target = requests.findByOrder(ipn.orderId());
        boolean success = ipn.resultCode().signum() == 0;
        if (target == null || !target.orderId().equals(ipn.orderId())
                || !target.requestKey().equals(ipn.requestId()) || target.amount().compareTo(ipn.amount()) != 0
                || (success && ipn.transId().signum() <= 0)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MOMO_IPN_INVALID", "Không xác minh được thông báo MoMo.");
        }

        String transactionRef = ipn.transId().signum() > 0 ? ipn.transId().toPlainString() : null;
        String resultCode = ipn.resultCode().toPlainString();
        // The verified MAC fingerprints the signed payload without retaining callback fields or credentials.
        events.process("IPN", target.id(), transactionRef, resultCode, verifiedSignature);
    }
}
