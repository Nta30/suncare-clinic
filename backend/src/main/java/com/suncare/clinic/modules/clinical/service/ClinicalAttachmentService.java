package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse;
import com.suncare.clinic.modules.media.service.ClinicalImageValidator;
import com.suncare.clinic.modules.media.service.CloudinaryClinicalClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ClinicalAttachmentService {
    private static final Logger LOG=LoggerFactory.getLogger(ClinicalAttachmentService.class);
    private final ClinicalAttachmentTransactions transactions;
    private final ClinicalImageValidator validator;
    private final CloudinaryClinicalClient cloudinary;
    private final ClinicalStoredImageReader reader;
    public ClinicalAttachmentService(ClinicalAttachmentTransactions transactions,ClinicalImageValidator validator,
            CloudinaryClinicalClient cloudinary,ClinicalStoredImageReader reader) {
        this.transactions=transactions; this.validator=validator; this.cloudinary=cloudinary; this.reader=reader;
    }
    public ClinicalAttachmentsResponse list(CurrentAccountResponse account,long orderId,long resultId,long roomId) { return transactions.list(account,orderId,resultId,roomId); }
    public ClinicalAttachmentsResponse upload(CurrentAccountResponse account,long orderId,long resultId,long roomId,String version,String key,MultipartFile file) {
        transactions.list(account,orderId,resultId,roomId);
        var image=validator.validate(file); // Image decoding is outside the SQL transaction.
        cloudinary.requireAvailable();
        String publicId=cloudinary.newId();
        var previous=transactions.prepare(account,orderId,resultId,roomId,version,key,image,publicId);
        if (previous!=null) return previous;
        var asset=cloudinary.upload(publicId,image);
        // On a commit/provider error the durable pending audit remains for reconciliation.
        var response=transactions.upload(account,orderId,resultId,roomId,version,key,image,asset);
        try {
            if (!transactions.referenced(publicId)) {
                cloudinary.destroy(publicId);
                transactions.cleaned(account.accountId(),resultId,publicId);
            }
        } catch (RuntimeException failure) { LOG.warn("Clinical asset cleanup pending: {}",publicId); }
        return response;
    }
    public ClinicalAttachmentsResponse delete(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId,String version) {
        var removed=transactions.delete(account,orderId,resultId,roomId,fileId,version);
        if (removed.content().publicId()!=null) {
            String publicId=removed.content().publicId();
            try {
                if (transactions.deletionCandidate(fileId,publicId)) {
                    cloudinary.destroy(publicId);
                    transactions.purged(account.accountId(),resultId,fileId,publicId);
                }
            } catch (RuntimeException failure) { LOG.warn("Clinical asset deletion pending: {}",publicId); }
        }
        return removed.response();
    }
    public Content read(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId) {
        var content=reader.read(transactions.content(account,orderId,resultId,roomId,fileId));
        return new Content(content.mime(),content.bytes());
    }
    public record Content(String mime,byte[] bytes) { }
}
