package com.suncare.clinic.modules.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.suncare.clinic.common.exception.ApiException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MomoSandboxClientTests {
    private static final String HOST = "https://test-payment.momo.vn";
    private static final String REDIRECT = "https://web.example.test/return";
    private static final String IPN = "https://api.example.test/ipn";
    private final RestClient.Builder builder = RestClient.builder().baseUrl(HOST);
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @Test
    void signsCheckoutAndReturnsProviderLinks() {
        server.expect(requestTo(HOST + "/v2/gateway/api/create"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"partnerCode":"partner-test","orderId":"order-1","requestId":"request-1",
                         "amount":300000,"ipnUrl":"https://api.example.test/ipn",
                         "redirectUrl":"https://web.example.test/return",
                         "orderInfo":"Thanh toan hoa don Suncare Clinic","extraData":"",
                         "requestType":"captureWallet","autoCapture":true,"lang":"vi",
                         "signature":"78aee47db2519ebc19137d2335bea91f7adf0c9005a1bd32efd3d351d516ab1f"}
                        """, org.springframework.test.json.JsonCompareMode.STRICT))
                .andRespond(withSuccess(response(300_000), MediaType.APPLICATION_JSON));

        var checkout = client("fixture-secret").createCheckout("order-1", "request-1", 300_000);
        assertEquals(HOST + "/pay", checkout.payUrl());
        assertEquals("provider-qr-data", checkout.qrCodeData());
        server.verify();
    }

    @Test
    void rejectsResponseForIncorrectAmount() {
        server.expect(requestTo(HOST + "/v2/gateway/api/create"))
                .andRespond(withSuccess(response(500_000), MediaType.APPLICATION_JSON));

        var error = assertThrows(ApiException.class,
                () -> client("fixture-secret").createCheckout("order-1", "request-1", 300_000));
        assertEquals("MOMO_CHECKOUT_UNAVAILABLE", error.getCode());
        server.verify();
    }

    @Test
    void signsQueryAndVerifiesMatchingProviderResponse() {
        expectQuery("partner-test", 300_000);
        var result = client("fixture-secret").query("order-1", BigDecimal.valueOf(300_000));
        assertEquals(0, result.resultCode());
        assertEquals("9812", result.transactionRef());
        server.verify();
    }

    @Test
    void rejectsQueryResponseWithWrongAmount() {
        expectQuery("partner-test", 300_001);
        var error = assertThrows(ApiException.class,
                () -> client("fixture-secret").query("order-1", BigDecimal.valueOf(300_000)));
        assertEquals("MOMO_QUERY_UNAVAILABLE", error.getCode());
        server.verify();
    }

    private void expectQuery(String partner, long amount) {
        server.expect(requestTo(HOST + "/v2/gateway/api/query")).andExpect(method(HttpMethod.POST))
                .andRespond(request -> {
                    var outgoing = (org.springframework.mock.http.client.MockClientHttpRequest) request;
                    var payload = new tools.jackson.databind.ObjectMapper().readTree(outgoing.getBodyAsString());
                    String queryId = payload.get("requestId").asString();
                    String canonical = "accessKey=fixture-access&orderId=order-1&partnerCode=partner-test&requestId=" + queryId;
                    try {
                        Mac mac = Mac.getInstance("HmacSHA256");
                        mac.init(new SecretKeySpec("fixture-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                        assertEquals(HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))),
                                payload.get("signature").asString());
                    } catch (java.security.GeneralSecurityException ex) {
                        throw new AssertionError(ex);
                    }
                    return withSuccess("""
                            {"partnerCode":"%s","orderId":"order-1","requestId":"%s",
                             "amount":%d,"transId":9812,"resultCode":0}
                            """.formatted(partner, queryId, amount), MediaType.APPLICATION_JSON).createResponse(request);
                });
    }

    @Test
    void failsBeforeCallingProviderWhenConfigurationOrAmountIsInvalid() {
        var missing = assertThrows(ApiException.class,
                () -> client("").createCheckout("order-1", "request-1", 300_000));
        var invalid = assertThrows(ApiException.class,
                () -> client("fixture-secret").createCheckout("order-1", "request-1", 999));
        assertEquals("MOMO_NOT_CONFIGURED", missing.getCode());
        assertEquals("MOMO_AMOUNT_OUT_OF_RANGE", invalid.getCode());
        server.verify();
    }

    private MomoSandboxClient client(String secretKey) {
        return new MomoSandboxClient(builder.build(), "partner-test", "fixture-access",
                secretKey, REDIRECT, IPN);
    }

    private static String response(int amount) {
        return """
                {"partnerCode":"partner-test","orderId":"order-1","requestId":"request-1",
                 "amount":%d,"resultCode":0,"payUrl":"%s/pay","qrCodeUrl":"provider-qr-data",
                 "responseTime":1000}
                """.formatted(amount, HOST);
    }
}
