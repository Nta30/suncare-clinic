package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.modules.clinical.repository.ClinicalOrderCancellationRepository;
import com.suncare.clinic.modules.clinical.repository.ClinicalOrderExpiryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ClinicalOrderExpiryService {
    private static final Logger log=LoggerFactory.getLogger(ClinicalOrderExpiryService.class);
    private final ClinicalOrderExpiryRepository expiry;
    private final ClinicalOrderCancellationRepository cancellation;
    private final TransactionTemplate transaction;

    public ClinicalOrderExpiryService(ClinicalOrderExpiryRepository expiry,
            ClinicalOrderCancellationRepository cancellation,PlatformTransactionManager manager) {
        this.expiry=expiry; this.cancellation=cancellation;
        transaction=new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public BatchResult refresh() {
        var ids=expiry.candidates();
        int expired=0,skipped=0,failed=0;
        for(long id:ids) {
            try {
                if(expireOne(id)) expired++;
                else skipped++;
            } catch(RuntimeException failure) {
                failed++;
                // Keep medical content and SQL parameters out of scheduler logs.
                log.warn("Clinical expiry failed: orderId={}, error={}",id,failure.getClass().getSimpleName());
            }
        }
        return new BatchResult(ids.size(),expired,skipped,failed);
    }

    public boolean expireOne(long orderId) {
        return Boolean.TRUE.equals(transaction.execute(status->{
            Long encounter=expiry.encounterId(orderId);
            if(encounter==null) return false;
            expiry.lock(encounter,orderId);
            String previous=expiry.eligibleStatus(orderId);
            if(previous==null) return false;
            Long invoice=cancellation.invoice(orderId);
            if(invoice==null || !"ISSUED".equals(cancellation.lockInvoice(invoice)) || !expiry.validLine(orderId,encounter))
                throw new IllegalStateException("Expired clinical order has no active issued invoice line");
            cancellation.expire(orderId,previous);
            return true;
        }));
    }

    public record BatchResult(int candidates,int expired,int skipped,int failed) { }
}
