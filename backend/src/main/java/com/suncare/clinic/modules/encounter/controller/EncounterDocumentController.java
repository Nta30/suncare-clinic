package com.suncare.clinic.modules.encounter.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterDocumentResponse;
import com.suncare.clinic.modules.encounter.service.EncounterDocumentService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/doctor/encounters/{encounterId}/clinical/print-detail")
public class EncounterDocumentController {
    private final EncounterDocumentService service;

    public EncounterDocumentController(EncounterDocumentService service) { this.service = service; }

    @GetMapping
    public ResponseEntity<EncounterDocumentResponse> read(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long encounterId, @RequestParam(required = false) Long prescriptionId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.read(account, encounterId, prescriptionId));
    }
}
