package com.suncare.clinic.modules.billing.controller;

import com.suncare.clinic.modules.billing.service.SepayService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
public class SepayWebhookController {
    private final SepayService sepay;
    public SepayWebhookController(SepayService sepay) { this.sepay=sepay; }
    @PostMapping(value="/api/payments/sepay/{mode}/webhook", consumes="application/json")
    public ResponseEntity<Map<String,Boolean>> receive(@PathVariable String mode, @RequestBody byte[] body,
            @RequestHeader(value="X-SePay-Timestamp",required=false) String timestamp,
            @RequestHeader(value="X-SePay-Signature",required=false) String signature) {
        sepay.requireMode(mode);
        sepay.webhook(body,timestamp,signature);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("success",true));
    }
}
