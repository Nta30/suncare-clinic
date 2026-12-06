package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MomoVerifiedEventService {
    private final MomoPaymentRequestRepository requests;
    private final TransactionTemplate transaction;
    private final MomoSettlementService settlement;
    private final ObjectMapper json;

    public MomoVerifiedEventService(MomoPaymentRequestRepository requests, TransactionTemplate transaction,
                                    MomoSettlementService settlement, ObjectMapper json) {
        this.requests = requests;
        this.transaction = transaction;
        this.settlement = settlement;
        this.json = json;
    }

    void process(String source, Observation observation, byte[] fingerprint) {
        String payloadHash = hash(fingerprint);
        String eventKey = "MOMO:" + source + ":" + observation.requestId() + ":" + payloadHash;
        // Allowlist only: never persist credentials, signature, message, orderInfo or customer data.
        var metadata = new LinkedHashMap<String,Object>();
        metadata.put("source", source);
        metadata.put("orderId", observation.orderId());
        metadata.put("requestKey", observation.requestKey());
        metadata.put("amount", observation.amount().toPlainString());
        metadata.put("providerResponseTime", observation.responseTime());
        metadata.put("matchesRequest", observation.matchesRequest());
        String payload = json.writeValueAsString(metadata);
        transaction.executeWithoutResult(status ->
                requests.recordVerifiedEvent(observation.requestId(), eventKey, observation.transactionRef(),
                        observation.resultCode(), payloadHash, payload));
        settlement.apply(eventKey);
    }

    record Observation(Long requestId, String orderId, String requestKey, String transactionRef,
                       String resultCode, BigDecimal amount, BigDecimal responseTime, boolean matchesRequest) {}

    private static String hash(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Không có SHA-256.", ex);
        }
    }
}
