package com.suncare.clinic.common.response;

import java.util.Map;

public record ApiError(String code, String message, Map<String, String> fieldErrors, Map<String, Object> details) {
    public ApiError(String code, String message, Map<String, String> fieldErrors) {
        this(code, message, fieldErrors, Map.of());
    }
    public ApiError(String code, String message) {
        this(code, message, Map.of(), Map.of());
    }
}
