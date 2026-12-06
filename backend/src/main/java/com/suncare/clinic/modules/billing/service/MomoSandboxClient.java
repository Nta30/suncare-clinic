package com.suncare.clinic.modules.billing.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.dto.MomoIpnRequest;
import java.net.URI;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class MomoSandboxClient {
    private static final String SANDBOX_HOST = "test-payment.momo.vn";
    private static final String ORDER_INFO = "Thanh toan hoa don Suncare Clinic";
    private final RestClient http;
    private final String partnerCode;
    private final String accessKey;
    private final String secretKey;
    private final String redirectUrl;
    private final String ipnUrl;

    @Autowired
    public MomoSandboxClient(
            @Value("${suncare.momo.partner-code}") String partnerCode,
            @Value("${suncare.momo.access-key}") String accessKey,
            @Value("${suncare.momo.secret-key}") String secretKey,
            @Value("${suncare.momo.redirect-url}") String redirectUrl,
            @Value("${suncare.momo.ipn-url}") String ipnUrl) {
        this(sandboxHttp(), partnerCode, accessKey, secretKey, redirectUrl, ipnUrl);
    }

    MomoSandboxClient(RestClient http, String partnerCode, String accessKey, String secretKey,
                      String redirectUrl, String ipnUrl) {
        this.http = http;
        this.partnerCode = partnerCode;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.redirectUrl = redirectUrl;
        this.ipnUrl = ipnUrl;
    }

    private static RestClient sandboxHttp() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(35));
        return RestClient.builder().requestFactory(factory)
                .baseUrl("https://" + SANDBOX_HOST).build();
    }

    public Checkout createCheckout(String orderId, String requestId, long amount) {
        requireConfiguration();
        validateAmount(amount);

        return sendCheckout(orderId, requestId, amount);
    }

    void requireConfiguration() {
        requireCredentials();
        if (!isHttpsUrl(ipnUrl) || !isHttpsUrl(redirectUrl)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MOMO_NOT_CONFIGURED",
                    "Chưa cấu hình đầy đủ MoMo Sandbox.");
        }
    }

    private void requireCredentials() {
        if (partnerCode.isBlank() || accessKey.isBlank() || secretKey.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MOMO_NOT_CONFIGURED",
                    "Chưa cấu hình đầy đủ MoMo Sandbox.");
        }
    }

    byte[] verifyIpn(MomoIpnRequest ipn) {
        requireCredentials();
        var fields = Map.ofEntries(
                Map.entry("amount", ipn.amount().toPlainString()), Map.entry("extraData", ipn.extraData()),
                Map.entry("message", ipn.message()), Map.entry("orderId", ipn.orderId()),
                Map.entry("orderInfo", ipn.orderInfo()), Map.entry("orderType", ipn.orderType()),
                Map.entry("partnerCode", ipn.partnerCode()), Map.entry("payType", ipn.payType()),
                Map.entry("requestId", ipn.requestId()), Map.entry("responseTime", ipn.responseTime().toPlainString()),
                Map.entry("resultCode", ipn.resultCode().toPlainString()), Map.entry("transId", ipn.transId().toPlainString()));
        byte[] received = HexFormat.of().parseHex(ipn.signature());
        if (!MessageDigest.isEqual(signature(fields), received) || !partnerCode.equals(ipn.partnerCode())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MOMO_IPN_INVALID", "Không xác minh được thông báo MoMo.");
        }
        return received;
    }

    boolean matchesCheckout(MomoIpnRequest ipn) {
        return ORDER_INFO.equals(ipn.orderInfo()) && ipn.extraData().isEmpty();
    }

    void validateAmount(long amount) {
        validateAmount(BigDecimal.valueOf(amount));
    }

    void validateAmount(BigDecimal amount) {
        if (amount.compareTo(BigDecimal.valueOf(1_000)) < 0 || amount.compareTo(BigDecimal.valueOf(50_000_000)) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MOMO_AMOUNT_OUT_OF_RANGE",
                    "MoMo hỗ trợ thanh toán từ 1.000 đến 50.000.000 đồng.");
        }
    }

    private Checkout sendCheckout(String orderId, String requestId, long amount) {
        Map<String, Object> body = new TreeMap<>(Map.of(
                "amount", amount, "extraData", "", "ipnUrl", ipnUrl,
                "orderId", orderId, "orderInfo", ORDER_INFO,
                "partnerCode", partnerCode, "redirectUrl", redirectUrl,
                "requestId", requestId, "requestType", "captureWallet"));
        body.put("signature", HexFormat.of().formatHex(signature(body)));
        body.put("lang", "vi");
        body.put("autoCapture", true);

        CreateResponse response;
        try {
            response = http.post().uri("/v2/gateway/api/create")
                    .contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(CreateResponse.class);
        } catch (RestClientException ex) {
            throw gatewayError();
        }
        if (response == null || !Integer.valueOf(0).equals(response.resultCode())
                || !partnerCode.equals(response.partnerCode()) || !orderId.equals(response.orderId())
                || !requestId.equals(response.requestId()) || !Long.valueOf(amount).equals(response.amount())
                || response.payUrl() == null || response.payUrl().length() > 2000
                || !isHttpsUrl(response.payUrl()) || !SANDBOX_HOST.equals(URI.create(response.payUrl()).getHost())) {
            throw gatewayError();
        }
        String qrCodeData = response.qrCodeUrl();
        if (qrCodeData != null && (qrCodeData.isBlank() || qrCodeData.length() > 4000)) {
            qrCodeData = null;
        }
        return new Checkout(response.payUrl(), qrCodeData);
    }

    public QueryResult query(String orderId, BigDecimal expectedAmount) {
        requireCredentials();
        String queryId = "Q-" + UUID.randomUUID();
        Map<String, Object> body = new TreeMap<>(Map.of(
                "orderId", orderId, "partnerCode", partnerCode, "requestId", queryId));
        body.put("signature", HexFormat.of().formatHex(signature(body)));
        body.put("lang", "vi");

        try {
            QueryResponse response = http.post().uri("/v2/gateway/api/query")
                    .contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(QueryResponse.class);
            if (response == null || !partnerCode.equals(response.partnerCode())
                    || !orderId.equals(response.orderId()) || !queryId.equals(response.requestId())
                    || response.resultCode() == null || response.amount() == null
                    || response.amount().signum() <= 0 || response.amount().scale() > 0
                    || response.amount().precision() > 19) {
                throw queryError();
            }
            int resultCode = response.resultCode().intValueExact();
            long transId = response.transId() == null ? 0 : response.transId().longValueExact();
            if (resultCode == 0 && transId <= 0) {
                throw queryError();
            }
            return new QueryResult(resultCode, transId > 0 ? Long.toString(transId) : null,
                    response.amount(), response.responseTime());
        } catch (RestClientException | ArithmeticException ex) {
            throw queryError();
        }
    }

    private static ApiException queryError() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "MOMO_QUERY_UNAVAILABLE",
                "Chưa nhận được kết quả đối soát hợp lệ từ MoMo. Hãy thử lại.");
    }

    private byte[] signature(Map<String, ?> fields) {
        var signedFields = new TreeMap<String, Object>(fields);
        signedFields.put("accessKey", accessKey);
        String canonical = signedFields.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("&"));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không thể ký yêu cầu MoMo.", ex);
        }
    }

    private static boolean isHttpsUrl(String value) {
        if (value == null) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static ApiException gatewayError() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "MOMO_CHECKOUT_UNAVAILABLE",
                "Chưa nhận được thông tin thanh toán hợp lệ từ MoMo.");
    }

    public record Checkout(String payUrl, String qrCodeData) {}
    public record QueryResult(int resultCode, String transactionRef, BigDecimal amount, BigDecimal responseTime) {
        // Kept only for compiling historical fixture callers; no amount means reconciliation is rejected.
        public QueryResult(int resultCode, String transactionRef) { this(resultCode, transactionRef, null, null); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record QueryResponse(String partnerCode, String requestId, String orderId,
                                 BigDecimal amount, BigDecimal transId, BigDecimal resultCode, BigDecimal responseTime) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CreateResponse(String partnerCode, String orderId, String requestId, Long amount,
                                  Integer resultCode, String payUrl, String qrCodeUrl) {}
}
