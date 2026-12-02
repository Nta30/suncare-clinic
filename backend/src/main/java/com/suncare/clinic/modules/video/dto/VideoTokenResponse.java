package com.suncare.clinic.modules.video.dto;

import java.time.Instant;

public record VideoTokenResponse(String url, String token, Instant expiresAt) {}
