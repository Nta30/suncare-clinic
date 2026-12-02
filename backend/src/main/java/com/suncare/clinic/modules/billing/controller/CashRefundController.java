package com.suncare.clinic.modules.billing.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.dto.*;
import com.suncare.clinic.modules.billing.service.CashRefundService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cashier/refund-requests")
public class CashRefundController {
    private final CashRefundService refunds;
    public CashRefundController(CashRefundService refunds) { this.refunds=refunds; }

    @GetMapping
    public CashRefundPageResponse search(@AuthenticationPrincipal CurrentAccountResponse account,
            @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="ALL") String status,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="10") int pageSize) {
        return refunds.search(account,search,status,page,pageSize);
    }

    @GetMapping("/{id}")
    public CashRefundDetailResponse detail(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long id) {
        return refunds.detail(account,id);
    }

    @PostMapping("/{id}/start")
    public CashRefundDetailResponse start(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long id,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody CashRefundStartRequest body) {
        return refunds.start(account,id,key,body);
    }

    @PostMapping("/{id}/refunds")
    public CashRefundRecordedResponse record(@AuthenticationPrincipal CurrentAccountResponse account,@PathVariable long id,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody CashRefundRecordRequest body) {
        return refunds.record(account,id,key,body);
    }
}
