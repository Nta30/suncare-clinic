package com.suncare.clinic.modules.video.service;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.video.dto.VideoTokenResponse;
import com.suncare.clinic.modules.video.repository.VideoRoomRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class VideoRoomService {
    private final VideoRoomRepository rooms;
    private final String url;
    private final String apiKey;
    private final byte[] apiSecret;

    public VideoRoomService(VideoRoomRepository rooms, @Value("${suncare.video.livekit.url:}") String url,
                            @Value("${suncare.video.livekit.api-key:}") String apiKey,
                            @Value("${suncare.video.livekit.api-secret:}") String apiSecret) {
        this.rooms = rooms;
        this.url = url;
        this.apiKey = apiKey;
        this.apiSecret = apiSecret.getBytes(StandardCharsets.UTF_8);
    }

    @Transactional
    public VideoTokenResponse issue(CurrentAccountResponse account, long appointmentId) {
        String appointmentStatus = lockAppointment(account, appointmentId);
        var encounter = rooms.lockEncounter(appointmentId);
        requireOpenEncounter(appointmentStatus, encounter);
        var session = rooms.findSession(encounter.id());
        if (session != null) requireOpenSession(session);
        if (!configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "VIDEO_NOT_CONFIGURED", "Dịch vụ video chưa được cấu hình.");
        }
        String room = session == null ? UUID.randomUUID().toString() : session.room();
        if (session == null) rooms.createSession(encounter.id(), room);
        return sign(room, account.accountId());
    }

    @Transactional
    public void participation(CurrentAccountResponse account, long appointmentId, UUID connectionId, boolean joined) {
        String appointmentStatus = lockAppointment(account, appointmentId);
        var encounter = rooms.lockEncounter(appointmentId);
        var session = encounter == null ? null : rooms.findSession(encounter.id());
        if (!joined) {
            // A late leave may arrive after completion or after another connection has opened.
            if (session != null) rooms.leave(session.id(), account.accountId(), connectionId.toString());
            return;
        }
        requireOpenEncounter(appointmentStatus, encounter);
        if (session == null) throw roomClosed();
        requireOpenSession(session);
        if (!rooms.hasParticipation(session.id(), account.accountId(), connectionId.toString())) {
            rooms.join(session.id(), account.accountId(), connectionId.toString());
        }
    }

    private String lockAppointment(CurrentAccountResponse account, long appointmentId) {
        Long patientId = account.roles().contains("PATIENT") ? account.patientId() : null;
        Long doctorId = account.roles().contains("DOCTOR") ? account.staffId() : null;
        String appointmentStatus = rooms.lockAppointment(appointmentId, patientId, doctorId);
        if (appointmentStatus == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "VIDEO_APPOINTMENT_NOT_FOUND", "Không tìm thấy lịch khám online.");
        }
        return appointmentStatus;
    }

    private static void requireOpenEncounter(String appointmentStatus, VideoRoomRepository.Encounter encounter) {
        if (!"BOOKED".equals(appointmentStatus) || encounter == null ||
                !Set.of("PLANNED", "IN_PROGRESS", "WAITING_CLS").contains(encounter.status())) {
            throw roomClosed();
        }
    }

    private static void requireOpenSession(VideoRoomRepository.Session session) {
        if (!Set.of("CREATED", "OPEN").contains(session.status())) {
            throw roomClosed();
        }
    }

    private boolean configured() {
        if (apiKey.isBlank() || apiSecret.length < 32) return false;
        try {
            URI endpoint = URI.create(url);
            return "wss".equalsIgnoreCase(endpoint.getScheme()) && endpoint.getHost() != null
                    && endpoint.getUserInfo() == null && endpoint.getQuery() == null && endpoint.getFragment() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private VideoTokenResponse sign(String room, long accountId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expires = now.plusSeconds(300);
        try {
            Mac identityMac = Mac.getInstance("HmacSHA256");
            identityMac.init(new SecretKeySpec(apiSecret, "HmacSHA256"));
            String identity = Base64.getUrlEncoder().withoutPadding().encodeToString(identityMac.doFinal(
                    ("participant:" + room + ":" + accountId).getBytes(StandardCharsets.UTF_8)));
            var claims = new JWTClaimsSet.Builder().issuer(apiKey).subject(identity)
                    .notBeforeTime(Date.from(now)).expirationTime(Date.from(expires))
                    .claim("video", Map.of("roomJoin", true, "room", room, "canPublish", true,
                            "canSubscribe", true, "canPublishData", false, "roomRecord", false,
                            "canPublishSources", List.of("camera", "microphone"))).build();
            var token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            token.sign(new MACSigner(apiSecret));
            return new VideoTokenResponse(url, token.serialize(), expires);
        } catch (JOSEException | GeneralSecurityException e) {
            throw new IllegalStateException("Could not sign video token", e);
        }
    }

    private static ApiException roomClosed() {
        return new ApiException(HttpStatus.CONFLICT, "VIDEO_ROOM_UNAVAILABLE", "Lượt khám hiện không thể tham gia phòng video.");
    }
}
