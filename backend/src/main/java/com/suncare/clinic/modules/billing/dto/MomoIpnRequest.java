package com.suncare.clinic.modules.billing.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MomoIpnRequest(
        @NotNull @Size(min = 1, max = 100) String partnerCode,
        @NotNull @Pattern(regexp = "[A-Za-z0-9._-]{1,150}") String orderId,
        @NotNull @Pattern(regexp = "[A-Za-z0-9._-]{1,100}") String requestId,
        @NotNull @Positive @Digits(integer = 19, fraction = 0) BigDecimal amount,
        @NotNull @Size(max = 255) String orderInfo,
        @NotNull @Pattern(regexp = "momo_wallet") String orderType,
        @NotNull @Digits(integer = 19, fraction = 0) BigDecimal transId,
        @NotNull @Digits(integer = 10, fraction = 0) BigDecimal resultCode,
        @NotNull @Size(max = 1024) String message,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{0,32}") String payType,
        @NotNull @Positive @Digits(integer = 19, fraction = 0) BigDecimal responseTime,
        @NotNull @Size(max = 1000) String extraData,
        @NotNull @Pattern(regexp = "[0-9a-fA-F]{64}") String signature) {
}
