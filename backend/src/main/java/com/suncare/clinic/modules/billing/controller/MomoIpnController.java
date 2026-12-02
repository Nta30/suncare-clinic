package com.suncare.clinic.modules.billing.controller;

import com.suncare.clinic.modules.billing.dto.MomoIpnRequest;
import com.suncare.clinic.modules.billing.service.MomoIpnService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MomoIpnController {
    private final MomoIpnService ipn;

    public MomoIpnController(MomoIpnService ipn) {
        this.ipn = ipn;
    }

    @PostMapping(path = "/api/payments/momo/ipn", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@Valid @RequestBody MomoIpnRequest request) {
        ipn.receive(request);
    }
}
