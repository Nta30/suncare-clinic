package com.suncare.clinic.modules.billing.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.HexFormat;

@Component
public class SepayConfiguration {
    public final boolean enabled;
    public final String mode, bank, account, name, prefix;
    private final String secret;

    public SepayConfiguration(@Value("${suncare.sepay.enabled:false}") boolean enabled,
            @Value("${suncare.sepay.mode:TEST}") String mode,
            @Value("${suncare.sepay.bank-code:MB}") String bank,
            @Value("${suncare.sepay.bank-account-number:}") String account,
            @Value("${suncare.sepay.bank-account-name:}") String name,
            @Value("${suncare.sepay.webhook-secret:}") String secret,
            @Value("${suncare.sepay.payment-prefix:SC}") String prefix) {
        this.enabled = enabled; this.mode = mode.strip(); this.bank = bank.strip();
        this.account = account.strip(); this.name = name.strip(); this.secret = secret;
        this.prefix = prefix.strip();
    }

    public boolean ready() {
        return enabled && java.util.Set.of("TEST", "LIVE").contains(mode) && "MB".equals(bank)
                && account.matches("[0-9]{4,25}") && !name.isBlank() && name.length() <= 150
                && secret.length() >= 32 && prefix.matches("[A-Z]{2,8}");
    }

    public String codePrefix() { return prefix + ("TEST".equals(mode) ? "T" : "L"); }

    public boolean authentic(byte[] body, String timestamp, String signature) {
        if (!ready() || body.length > 65536 || timestamp == null || signature == null
                || !timestamp.matches("[0-9]{10,11}") || !signature.matches("sha256=[0-9a-fA-F]{64}")) return false;
        try {
            long seconds = Long.parseLong(timestamp);
            if (Math.abs(Instant.now().getEpochSecond() - seconds) > 300) return false;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature.substring(7)));
        } catch (Exception ignored) { return false; }
    }
}
