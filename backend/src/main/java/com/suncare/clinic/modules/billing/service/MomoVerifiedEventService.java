package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MomoVerifiedEventService {
    private final MomoPaymentRequestRepository requests;
    private final TransactionTemplate transaction;
    private final MomoSettlementService settlement;

    public MomoVerifiedEventService(MomoPaymentRequestRepository requests, TransactionTemplate transaction,
                                    MomoSettlementService settlement) {
        this.requests = requests;
        this.transaction = transaction;
        this.settlement = settlement;
    }

    void process(String source, long requestId, String transactionRef, String resultCode, byte[] fingerprint) {
        String eventKey = "MOMO:" + source + ":" + requestId + ":"
                + (transactionRef == null ? "0" : transactionRef) + ":" + resultCode;
        transaction.executeWithoutResult(status ->
                requests.recordVerifiedEvent(requestId, eventKey, transactionRef, resultCode, hash(fingerprint)));
        settlement.apply(eventKey);
    }

    private static String hash(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Không có SHA-256.", ex);
        }
    }
}
