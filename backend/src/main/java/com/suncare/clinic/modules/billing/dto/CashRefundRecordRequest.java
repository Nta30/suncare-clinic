package com.suncare.clinic.modules.billing.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record CashRefundRecordRequest(@NotBlank @Size(max=24) String version,
        @NotNull @DecimalMin("1") @Digits(integer=19,fraction=0) BigDecimal amount,
        @NotBlank @Pattern(regexp="CASH") String method,
        @NotBlank @Size(max=150) String externalReference,
        @NotNull @AssertTrue Boolean paidConfirmed) { }
