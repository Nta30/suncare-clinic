package com.suncare.clinic.modules.media.controller;

import com.suncare.clinic.modules.media.service.ClinicalMediaPolicy;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ClinicalMediaPolicyController {
    private final ClinicalMediaPolicy policy;
    public ClinicalMediaPolicyController(ClinicalMediaPolicy policy) { this.policy=policy; }
    @GetMapping("/api/lab/media-policy")
    public Policy read() { return new Policy(policy.available(),policy.maxBytes,policy.maxImages); }
    public record Policy(boolean available,long maxBytes,int maxImages) { }
}
