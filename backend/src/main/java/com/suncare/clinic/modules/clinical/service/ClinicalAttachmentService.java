package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse;
import com.suncare.clinic.modules.media.service.ClinicalImageValidator;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ClinicalAttachmentService {
    private final ClinicalAttachmentTransactions transactions;
    private final ClinicalImageValidator validator;
    public ClinicalAttachmentService(ClinicalAttachmentTransactions transactions,ClinicalImageValidator validator) { this.transactions=transactions; this.validator=validator; }
    public ClinicalAttachmentsResponse list(CurrentAccountResponse account,long orderId,long resultId,long roomId) { return transactions.list(account,orderId,resultId,roomId); }
    public ClinicalAttachmentsResponse upload(CurrentAccountResponse account,long orderId,long resultId,long roomId,String version,String key,MultipartFile file) {
        transactions.list(account,orderId,resultId,roomId);
        var image=validator.validate(file); // Image decoding is outside the SQL transaction.
        return transactions.upload(account,orderId,resultId,roomId,version,key,image);
    }
    public ClinicalAttachmentsResponse delete(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId,String version) { return transactions.delete(account,orderId,resultId,roomId,fileId,version); }
    public Content read(CurrentAccountResponse account,long orderId,long resultId,long roomId,long fileId) {
        var content=transactions.content(account,orderId,resultId,roomId,fileId);
        return new Content(content.mime(),content.bytes());
    }
    public record Content(String mime,byte[] bytes) { }
}
