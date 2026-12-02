package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.billing.dto.*;
import com.suncare.clinic.modules.billing.repository.CashRefundRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
public class CashRefundService {
    private final CashRefundRepository refunds;
    private final InvoiceRepository commands;
    public CashRefundService(CashRefundRepository refunds,InvoiceRepository commands) {
        this.refunds=refunds; this.commands=commands;
    }

    private void actor(CurrentAccountResponse account) {
        if(account==null || account.staffId()==null || !account.roles().contains("CASHIER")
                || !account.permissions().contains("REFUND_PROCESS") || !refunds.activeCashier(account.accountId(),account.staffId()))
            throw new ApiException(HttpStatus.FORBIDDEN,"REFUND_ACCESS_DENIED","Cần thu ngân đang hoạt động có quyền xử lý hoàn tiền.");
    }

    @Transactional
    public CashRefundPageResponse search(CurrentAccountResponse account,String search,String status,int page,int size) {
        actor(account);
        if(search==null || search.length()>100 || !List.of("ALL","REQUESTED","PROCESSING","COMPLETED").contains(status)
                || page<1 || page>1000000 || size<1 || size>50)
            throw bad("INVALID_REFUND_SEARCH","Bộ lọc hoặc phân trang yêu cầu hoàn không hợp lệ.");
        return refunds.search(search.strip(),status,page,size);
    }

    private Locked lock(CurrentAccountResponse account,long requestId) {
        actor(account);
        var source=refunds.source(requestId);
        if(source==null) throw notFound();
        if(source.encounterId()==null || source.appointmentId()==null || !"ONSITE".equals(source.visitMode()))
            throw conflict("REFUND_SOURCE_UNSUPPORTED","Luồng hoàn tiền online chưa được mở ở bước này.");
        refunds.lockSource(source);
        commands.lockClinicalOrders(source.invoiceId());
        if(!refunds.lockInvoice(source)) throw conflict("REFUND_SOURCE_INVALID","Hóa đơn nguồn không còn hợp lệ.");
        BigDecimal payment=refunds.lockPayment(source);
        if(payment==null) throw conflict("REFUND_SOURCE_INVALID","Khoản thu nguồn không hợp lệ.");
        var allocations=refunds.allocations(source.paymentId());
        var requests=refunds.requests(source.paymentId());
        var request=requests.stream().filter(r->r.id()==requestId).findFirst().orElseThrow(this::notFound);
        return new Locked(source,payment,allocations,requests,request);
    }

    @Transactional
    public CashRefundDetailResponse detail(CurrentAccountResponse account,long requestId) {
        var locked=lock(account,requestId);
        validateLedger(locked);
        return refunds.detail(requestId,false);
    }

    @Transactional
    public CashRefundDetailResponse start(CurrentAccountResponse account,long requestId,String key,CashRefundStartRequest body) {
        var locked=lock(account,requestId);
        commandKey(key); version(body.version());
        String type="CASH_REFUND_START",hash=hash(requestId+":"+body.version());
        commands.lockCommand(type,key);
        var receipt=commands.receipt(type,key);
        if(receipt!=null) {
            same(receipt,account,hash);
            if(receipt.invoiceId()!=requestId) throw conflict("IDEMPOTENCY_CONFLICT","Khóa yêu cầu đã dùng cho yêu cầu hoàn khác.");
            return refunds.detail(requestId,true);
        }
        var request=locked.request();
        validateLedger(locked);
        changed(request.version(),body.version());
        if(!List.of("REQUESTED","PROCESSING").contains(request.status()))
            throw conflict("REFUND_REQUEST_COMPLETED","Yêu cầu đã được hoàn đủ tiền.");
        if("REQUESTED".equals(request.status())) {
            refunds.processing(requestId);
            refunds.audit(account.accountId(),"REFUND_PROCESSING_STARTED","RefundRequest",requestId);
        }
        refunds.receipt(account.accountId(),type,key,hash,"RefundRequest",requestId);
        return refunds.detail(requestId,false);
    }

    @Transactional
    public CashRefundRecordedResponse record(CurrentAccountResponse account,long requestId,String key,CashRefundRecordRequest body) {
        var locked=lock(account,requestId);
        commandKey(key); version(body.version());
        String type="CASH_REFUND_RECORD",hash=hash(requestId+":"+body.version()+":"+body.amount().toPlainString()
                +":"+body.method()+":"+body.externalReference().strip()+":"+body.paidConfirmed());
        commands.lockCommand(type,key);
        var receipt=commands.receipt(type,key);
        if(receipt!=null) {
            same(receipt,account,hash);
            var refund=refunds.refunds(requestId).stream().filter(r->r.id()==receipt.invoiceId()).findFirst().orElseThrow(this::notFound);
            return new CashRefundRecordedResponse(refund,refunds.detail(requestId,true),true);
        }
        validateLedger(locked);
        var request=locked.request();
        changed(request.version(),body.version());
        if(!"PROCESSING".equals(request.status()))
            throw conflict("REFUND_NOT_PROCESSING","Cần bắt đầu xử lý yêu cầu trước khi ghi nhận tiền đã chi.");
        if(body.amount().compareTo(request.remaining())>0)
            throw conflict("REFUND_EXCEEDS_REMAINING","Số tiền vượt phần còn được hoàn của yêu cầu.");
        BigDecimal otherReserved=locked.requests().stream().filter(r->r.id()!=requestId)
                .map(CashRefundRepository.Request::remaining).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal paid=locked.requests().stream().map(CashRefundRepository.Request::paid).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(body.amount().compareTo(locked.payment().subtract(paid).subtract(otherReserved))>0)
            throw conflict("REFUND_EXCEEDS_PAYMENT","Khoản thu không còn đủ tiền để hoàn yêu cầu này.");
        if(refunds.referenceExists(requestId,body.externalReference().strip()))
            throw conflict("REFUND_REFERENCE_USED","Mã biên nhận này đã được ghi cho yêu cầu. Hãy kiểm tra khoản chi đã có, không giao tiền lại.");
        long id=refunds.insert(requestId,account.accountId(),key,body);
        boolean completed=body.amount().compareTo(request.remaining())==0;
        refunds.updateStatus(requestId,completed);
        refunds.audit(account.accountId(),"CASH_REFUND_RECORDED","Refund",id);
        if(completed) refunds.audit(account.accountId(),"REFUND_REQUEST_COMPLETED","RefundRequest",requestId);
        refunds.receipt(account.accountId(),type,key,hash,"Refund",id);
        var refund=refunds.refunds(requestId).stream().filter(r->r.id()==id).findFirst().orElseThrow(this::notFound);
        return new CashRefundRecordedResponse(refund,refunds.detail(requestId,false),false);
    }

    private void validateLedger(Locked locked) {
        var allocations=new HashMap<Long,CashRefundRepository.Allocation>();
        BigDecimal allocated=BigDecimal.ZERO,requested=BigDecimal.ZERO,unallocatedRequested=BigDecimal.ZERO;
        var byAllocation=new HashMap<Long,BigDecimal>();
        for(var allocation:locked.allocations()) {
            if(allocation.invoiceId()!=locked.source().invoiceId()) throw invalidSource();
            allocations.put(allocation.id(),allocation);
            allocated=allocated.add(allocation.amount());
        }
        for(var request:locked.requests()) {
            if(request.paid().compareTo(request.amount())>0 || request.paid().signum()<0
                    || ("COMPLETED".equals(request.status()) && request.remaining().signum()!=0)
                    || ("REQUESTED".equals(request.status()) && request.paid().signum()!=0)
                    || ("PROCESSING".equals(request.status()) && request.remaining().signum()<=0)) throw invalidSource();
            requested=requested.add(request.amount());
            if("LINE_CANCELLED".equals(request.reason())) {
                var allocation=allocations.get(request.allocationId());
                if(allocation==null || !"CANCELLED".equals(allocation.status())) throw invalidSource();
                byAllocation.merge(allocation.id(),request.amount(),BigDecimal::add);
            } else {
                if(request.allocationId()!=null) throw invalidSource();
                unallocatedRequested=unallocatedRequested.add(request.amount());
            }
        }
        if(allocated.compareTo(locked.payment())>0 || requested.compareTo(locked.payment())>0
                || unallocatedRequested.compareTo(locked.payment().subtract(allocated))>0) throw invalidSource();
        for(var entry:byAllocation.entrySet()) if(entry.getValue().compareTo(allocations.get(entry.getKey()).amount())>0) throw invalidSource();
    }

    private void same(InvoiceRepository.Receipt receipt,CurrentAccountResponse account,String hash) {
        if(receipt.accountId()!=account.accountId() || !receipt.hash().equals(hash))
            throw conflict("IDEMPOTENCY_CONFLICT","Khóa yêu cầu đã dùng cho tài khoản hoặc nội dung khác.");
    }
    private void changed(String actual,String expected) {
        if(!actual.equals(expected)) throw conflict("REFUND_VERSION_CONFLICT","Yêu cầu hoàn đã thay đổi. Hãy tải lại và kiểm tra tiền đã chi.");
    }
    private void commandKey(String key) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,100}")) throw bad("INVALID_IDEMPOTENCY_KEY","Khóa yêu cầu không hợp lệ.");
    }
    private void version(String value) {
        try { if(Base64.getDecoder().decode(value).length==8) return; }
        catch(IllegalArgumentException ignored) { }
        throw bad("INVALID_VERSION","Phiên bản yêu cầu hoàn không hợp lệ.");
    }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
    private ApiException invalidSource() { return conflict("REFUND_SOURCE_INVALID","Phân bổ hoặc yêu cầu hoàn không khớp khoản thu nguồn. Cần đối soát trước khi ghi nhận chi."); }
    private ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND,"REFUND_REQUEST_NOT_FOUND","Không tìm thấy yêu cầu hoàn trong phạm vi xử lý."); }
    private ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
    private ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
    private record Locked(CashRefundRepository.Source source,BigDecimal payment,List<CashRefundRepository.Allocation> allocations,
            List<CashRefundRepository.Request> requests,CashRefundRepository.Request request) { }
}
