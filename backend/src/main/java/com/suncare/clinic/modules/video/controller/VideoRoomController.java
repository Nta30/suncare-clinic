package com.suncare.clinic.modules.video.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.video.dto.VideoTokenResponse;
import com.suncare.clinic.modules.video.service.VideoRoomService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import java.util.UUID;

@RestController
public class VideoRoomController {
    private final VideoRoomService rooms;

    public VideoRoomController(VideoRoomService rooms) {
        this.rooms = rooms;
    }

    @PostMapping("/api/video/appointments/{appointmentId}/token")
    public ResponseEntity<VideoTokenResponse> issue(@AuthenticationPrincipal CurrentAccountResponse account,
                                                    @PathVariable long appointmentId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rooms.issue(account, appointmentId));
    }

    @PutMapping("/api/video/appointments/{appointmentId}/participation/{connectionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void join(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable long appointmentId,
                     @PathVariable UUID connectionId) {
        rooms.participation(account, appointmentId, connectionId, true);
    }

    @DeleteMapping("/api/video/appointments/{appointmentId}/participation/{connectionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable long appointmentId,
                      @PathVariable UUID connectionId) {
        rooms.participation(account, appointmentId, connectionId, false);
    }
}
