package com.suncare.clinic.modules.billing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CashRefundStartRequest(@NotBlank @Size(max=24) String version) { }
