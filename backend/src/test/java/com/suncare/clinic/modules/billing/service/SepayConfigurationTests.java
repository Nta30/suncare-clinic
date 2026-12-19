package com.suncare.clinic.modules.billing.service;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.jupiter.api.Assertions.*;

class SepayConfigurationTests {
    private static final String SECRET="fictional-sepay-unit-test-secret-32-characters";
    private SepayConfiguration config(boolean enabled,String mode,String account,String secret) {
        return new SepayConfiguration(enabled,mode,"MB",account,"TEST ONLY",secret,"SC");
    }
    @Test void missingConfigurationDoesNotPreventConstructionAndNeverEnablesPayments() {
        assertFalse(config(false,"TEST","","").ready());
        assertFalse(config(true,"TEST","","").ready());
        assertFalse(config(true,"INVALID","9999999999",SECRET).ready());
        assertTrue(config(true,"TEST","9999999999",SECRET).ready());
        assertEquals("SCT",config(true,"TEST","9999999999",SECRET).codePrefix());
        assertEquals("SCL",config(true,"LIVE","9999999999",SECRET).codePrefix());
    }
    @Test void hmacUsesExactRawBytesAndRejectsTamperingExpiredOrMalformedSignatures() throws Exception {
        var config=config(true,"TEST","9999999999",SECRET);
        byte[] body="{\"content\":\"chuyển tiền\", \"id\":1}".getBytes(StandardCharsets.UTF_8);
        String timestamp=Long.toString(Instant.now().getEpochSecond());
        Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        mac.update((timestamp+".").getBytes(StandardCharsets.UTF_8));
        String signature="sha256="+HexFormat.of().formatHex(mac.doFinal(body));
        assertTrue(config.authentic(body,timestamp,signature));
        assertFalse(config.authentic("{}".getBytes(StandardCharsets.UTF_8),timestamp,signature));
        assertFalse(config.authentic(body,"1000000000",signature));
        assertFalse(config.authentic(body,timestamp,"sha256=wrong"));
        assertFalse(config.authentic(body,null,null));
        assertFalse(config.authentic(new byte[65537],timestamp,signature));
    }
}
