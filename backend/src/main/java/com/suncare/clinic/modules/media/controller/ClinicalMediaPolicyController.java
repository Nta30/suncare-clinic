package com.suncare.clinic.modules.media.controller;

import com.suncare.clinic.modules.media.service.ClinicalMediaPolicy;
import com.suncare.clinic.modules.media.service.CloudinaryClinicalClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ClinicalMediaPolicyController {
    private final ClinicalMediaPolicy policy;
    private final CloudinaryClinicalClient cloudinary;
    public ClinicalMediaPolicyController(ClinicalMediaPolicy policy,CloudinaryClinicalClient cloudinary) {
        this.policy=policy; this.cloudinary=cloudinary;
    }
    @GetMapping("/api/lab/media-policy")
    public Policy read() { return new Policy(cloudinary.available(),policy.maxBytes,policy.maxImages); }
    public record Policy(boolean available,long maxBytes,int maxImages) { }
}
