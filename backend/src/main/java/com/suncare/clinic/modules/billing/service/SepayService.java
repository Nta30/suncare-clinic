package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.repository.*;
import com.suncare.clinic.modules.billing.dto.InvoicePrintResponse.SepayGuidance;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.net.URLEncoder;

@Service
public class SepayService {
    private final SepayConfiguration config;
    private final SepayRepository sepay;
    private final CashPaymentRepository payments;
    private final InvoiceRepository invoices;
    private final MomoPaymentRequestRepository eligibility;
    private final MomoSettlementRepository events;
    private final PaymentAllocationService allocation;
    private final ObjectMapper json;
    private final com.suncare.clinic.modules.clinical.service.SepayClinicalQueueService queue;
    private final TransactionTemplate transaction;
    public SepayService(SepayConfiguration config, SepayRepository sepay, CashPaymentRepository payments,
            InvoiceRepository invoices, MomoPaymentRequestRepository eligibility, MomoSettlementRepository events,
            PaymentAllocationService allocation, ObjectMapper json,
            com.suncare.clinic.modules.clinical.service.SepayClinicalQueueService queue, TransactionTemplate transaction) {
        this.config=config; this.sepay=sepay; this.payments=payments; this.invoices=invoices;
        this.eligibility=eligibility; this.events=events; this.allocation=allocation; this.json=json;
        this.queue=queue;
        this.transaction=transaction;
    }
    private String snapshot() { return config.mode+":"+config.bank+":"+config.account+":"+config.name+":"+config.prefix; }
    private String encode(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8); }
    public void requireMode(String mode) {
        if(!mode.equals(config.mode.toLowerCase(Locale.ROOT))) throw new ApiException(HttpStatus.NOT_FOUND,"SEPAY_MODE_MISMATCH","Không có endpoint cho môi trường này.");
    }

    // Caller has already checked doctor ownership or cashier permission. Same locks as CASH/MOMO.
    public SepayGuidance printPayment(long invoiceId) {
        if(!config.ready()) return new SepayGuidance(config.enabled?"NOT_CONFIGURED":"DISABLED",config.mode,null,null,null,null,null,null);
        if(!sepay.matchesDatabase(config.mode)) return new SepayGuidance("ENVIRONMENT_MISMATCH",config.mode,null,null,null,null,null,null);
        var source=payments.source(invoiceId);
        if(source==null || source.encounterId()==null || source.appointmentId()==null || !eligibility.isOnsiteInvoice(invoiceId)) return null;
        payments.lockSource(source); invoices.lockClinicalOrders(invoiceId); invoices.lockInvoice(source.encounterId(),invoiceId);
        var lines=payments.balances(invoiceId);
        BigDecimal due=lines.stream().map(line->line.outstanding()).reduce(BigDecimal.ZERO,BigDecimal::add);
        var request=sepay.forInvoice(invoiceId,config.mode);
        var invoice=invoices.detail(source.encounterId(),invoiceId,false);
        String state=invoice==null || !"ISSUED".equals(invoice.status())?"NOT_PAYABLE":due.signum()==0?"PAID":!eligibility.isPayableInvoice(invoiceId)
                || !CashPaymentService.payableOrders(source.encounterId(),lines,payments.orderLines(invoiceId))?"NOT_PAYABLE":"READY";
        if("READY".equals(state) && request==null) {
            var random=new java.security.SecureRandom(); var digits=new StringBuilder();
            for(int n=0;n<20;n++) digits.append(random.nextInt(10));
            request=sepay.create(invoiceId,config.mode,config.codePrefix()+digits,due,snapshot());
            events.audit("SEPAY_REFERENCE_CREATED","PaymentRequest",request.id());
        }
        if(request!=null && !snapshot().equals(request.snapshot())) state="CONFIG_CHANGED";
        String ref=request==null?null:request.reference();
        String url="READY".equals(state)?"https://vietqr.app/img?acc="+encode(config.account)+"&bank=MB&amount="+due.toBigIntegerExact()+"&des="+encode(ref):null;
        return new SepayGuidance(state,config.mode,due,config.bank,config.account,config.name,ref,url,queue.awaitingRoom(source.encounterId()));
    }

    public void webhook(byte[] body, String timestamp, String signature) {
        transaction.executeWithoutResult(status -> applyWebhook(body,timestamp,signature));
    }
    private void applyWebhook(byte[] body, String timestamp, String signature) {
        if(!config.ready()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"SEPAY_UNAVAILABLE","SePay chưa được cấu hình.");
        if(!sepay.matchesDatabase(config.mode)) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"SEPAY_ENVIRONMENT_MISMATCH","Cấu hình SePay không khớp môi trường database.");
        if(!config.authentic(body,timestamp,signature)) throw new ApiException(HttpStatus.UNAUTHORIZED,"SEPAY_AUTH_INVALID","Xác thực webhook không hợp lệ.");
        JsonNode payload;
        try { payload=json.readTree(body); } catch(Exception failure) { throw invalid(); }
        if(payload==null || !payload.isObject() || !payload.path("id").isIntegralNumber() || !payload.path("id").canConvertToLong()
                || payload.path("id").asLong()<=0 || !payload.path("transferAmount").isIntegralNumber()
                || payload.path("transferAmount").decimalValue().signum()<=0
                || payload.path("transferAmount").decimalValue().precision()>19) throw invalid();
        String key="SEPAY:"+config.mode+":"+payload.path("id").asLong();
        String hash;
        try { hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body)); } catch(Exception impossible) { throw new IllegalStateException(); }
        invoices.lockCommand("SEPAY_EVENT",key);
        String previous=sepay.eventHash(key);
        if(previous!=null) {
            if(!previous.equals(hash)) throw new ApiException(HttpStatus.CONFLICT,"SEPAY_EVENT_CONFLICT","Mã giao dịch đã nhận với dữ liệu khác.");
            return;
        }
        String bankRef=text(payload,"referenceCode",100);
        String content=text(payload,"content",4000).toUpperCase(Locale.ROOT);
        var matcher=Pattern.compile("(?<![A-Z0-9])"+config.codePrefix()+"[0-9]{20}(?![A-Z0-9])").matcher(content);
        String reference=matcher.find()?matcher.group():null;
        boolean ambiguous=matcher.find();
        String code=text(payload,"code",80).toUpperCase(Locale.ROOT);
        var request=reference==null || ambiguous?null:sepay.byReference(reference,config.mode);
        boolean recipient=config.account.equals(text(payload,"accountNumber",50))
                && Set.of("MB","MBBANK").contains(text(payload,"gateway",60).toUpperCase(Locale.ROOT));
        String status=!recipient || !"in".equals(text(payload,"transferType",10))?"REJECTED":"REVIEW";
        var amount=payload.path("transferAmount").decimalValue();
        Instant paidAt=null;
        try { paidAt=LocalDateTime.parse(text(payload,"transactionDate",30),DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(java.time.format.ResolverStyle.STRICT)).atZone(ZoneId.of("Asia/Saigon")).toInstant(); }
        catch(Exception ignored) { /* Keep authenticated evidence without applying malformed bank dates. */ }
        String transaction=config.mode+":"+config.account+":"+(bankRef.isBlank()?"ID:"+payload.path("id").asLong():"BANK:"+bankRef);
        String safe=json.writeValueAsString(Map.of("mode",config.mode,"amount",amount,"sepayId",payload.path("id").asLong(),
                "referenceMatched",request!=null,"recipientMatched",recipient));
        if(!recipient || !"in".equals(text(payload,"transferType",10)) || request==null || !snapshot().equals(request.snapshot())
                || (!code.isBlank() && !code.equals(reference)) || paidAt==null || paidAt.isAfter(Instant.now().plusSeconds(300))) {
            long eventId=sepay.event(key,request==null?null:request.id(),transaction,hash,safe);
            events.finish(eventId,status); return;
        }
        // Acquire the scheduling/source locks before inserting rows with PaymentRequest FKs.
        // Otherwise two different receipts can hold FK locks while waiting for each other's update.
        queue.lockScheduling();
        var source=payments.source(request.invoiceId());
        if(source==null || source.encounterId()==null || source.appointmentId()==null || !eligibility.isOnsiteInvoice(request.invoiceId())) {
            long eventId=sepay.event(key,request.id(),transaction,hash,safe);
            events.finish(eventId,"REVIEW"); return;
        }
        payments.lockSource(source); invoices.lockClinicalOrders(request.invoiceId()); invoices.lockInvoice(source.encounterId(),request.invoiceId());
        long eventId=sepay.event(key,request.id(),transaction,hash,safe);
        invoices.lockCommand("SEPAY_BANK_TRANSACTION",transaction);
        if(sepay.recorded(transaction)) { events.finish(eventId,"REVIEW"); return; }
        long paymentId=sepay.payment(request,transaction,key,amount,paidAt);
        boolean payable=eligibility.isPayableInvoice(request.invoiceId());
        BigDecimal remainder=payable?allocation.allocate(request.invoiceId(),source.encounterId(),paymentId,amount):amount;
        if(payable) queue.enqueue(source.encounterId());
        if(payable && payments.balances(request.invoiceId()).stream().allMatch(line->line.outstanding().signum()==0)) sepay.succeeded(request.id());
        events.audit("SEPAY_PAYMENT_CONFIRMED","Payment",paymentId);
        events.finish(eventId,payable && remainder.signum()==0?"APPLIED":"REVIEW");
    }
    private String text(JsonNode payload,String field,int max) {
        var value=payload.get(field);
        if(value==null || value.isNull()) return "";
        if(!value.isTextual() || value.asText().length()>max) throw invalid();
        return value.asText();
    }
    private ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"SEPAY_PAYLOAD_INVALID","Dữ liệu webhook không hợp lệ."); }
}
