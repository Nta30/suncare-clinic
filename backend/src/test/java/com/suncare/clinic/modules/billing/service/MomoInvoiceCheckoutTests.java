package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.billing.dto.InvoiceBalanceResponse.LineBalance;
import com.suncare.clinic.modules.billing.dto.InvoiceResponse;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository.Request;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.SimpleTransactionStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class MomoInvoiceCheckoutTests {
    private final TransactionTemplate transaction=mock(TransactionTemplate.class);
    private final CashPaymentRepository payments=mock(CashPaymentRepository.class);
    private final InvoiceRepository invoices=mock(InvoiceRepository.class);
    private final MomoPaymentRequestRepository requests=mock(MomoPaymentRequestRepository.class);
    private final MomoSandboxClient gateway=mock(MomoSandboxClient.class);
    private final MomoInvoiceCheckoutService checkout=new MomoInvoiceCheckoutService(transaction,payments,invoices,requests,gateway);

    @Test void checkoutStoresProviderQrButDoesNotConfirmMoney() {
        when(transaction.execute(any())).thenAnswer(call->((TransactionCallback<?>)call.getArgument(0)).doInTransaction(new SimpleTransactionStatus()));
        when(payments.source(1)).thenReturn(new CashPaymentRepository.Source(10L,20L));
        when(requests.isOnsiteInvoice(1)).thenReturn(true);
        when(requests.isPayableInvoice(1)).thenReturn(true);
        var invoice=mock(InvoiceResponse.class); when(invoice.status()).thenReturn("ISSUED");
        when(invoices.detail(10,1,false)).thenReturn(invoice);
        when(payments.balances(1)).thenReturn(List.of(new LineBalance(2,1,"EXAMINATION","ACTIVE",BigDecimal.valueOf(500000),BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.valueOf(500000))));
        when(payments.orderLines(1)).thenReturn(List.of());
        var created=new Request("SC-fixture","SC-fixture",500000,Instant.now().plusSeconds(300),null,null,false);
        var saved=new Request("SC-fixture","SC-fixture",500000,created.expiresAt(),"https://test-payment.momo.vn/pay","provider-qr",false);
        when(requests.unresolved(1)).thenReturn(null,created,saved);
        when(requests.insert(1,500000)).thenReturn(created);
        when(gateway.createCheckout("SC-fixture","SC-fixture",500000)).thenReturn(new MomoSandboxClient.Checkout(saved.payUrl(),saved.qrCodeData()));
        assertEquals("provider-qr",checkout.create(1).qrCodeData());
        verify(requests).publishCheckout("SC-fixture",saved.payUrl(),"provider-qr");
        verify(payments,never()).allocate(anyLong(),anyLong(),any());
        verify(payments,never()).ready(anyLong(),anyLong(),anyInt());
    }

    @Test void checkoutRefusesLegacyHoldBeforeProviderOrRequestCreation() {
        when(transaction.execute(any())).thenAnswer(call->((TransactionCallback<?>)call.getArgument(0)).doInTransaction(new SimpleTransactionStatus()));
        when(payments.source(1)).thenReturn(new CashPaymentRepository.Source(null,null));
        assertEquals("INVOICE_NOT_FOUND",assertThrows(ApiException.class,()->checkout.create(1)).getCode());
        verifyNoInteractions(gateway,requests);
    }

    @Test void checkoutRefusesClosedEncounterBeforeCreatingQrOrRequest() {
        when(transaction.execute(any())).thenAnswer(call->((TransactionCallback<?>)call.getArgument(0)).doInTransaction(new SimpleTransactionStatus()));
        when(payments.source(1)).thenReturn(new CashPaymentRepository.Source(10L,20L));
        when(requests.isOnsiteInvoice(1)).thenReturn(true);
        when(requests.isPayableInvoice(1)).thenReturn(false);
        assertEquals("INVOICE_NOT_PAYABLE",assertThrows(ApiException.class,()->checkout.create(1)).getCode());
        verifyNoInteractions(gateway);
        verify(requests,never()).insert(anyLong(),anyLong());
    }

    @Test void cancelledUnpaidInvoiceIsNotReportedAsPaidOnPrint() {
        when(transaction.execute(any())).thenAnswer(call->((TransactionCallback<?>)call.getArgument(0)).doInTransaction(new SimpleTransactionStatus()));
        when(payments.source(1)).thenReturn(new CashPaymentRepository.Source(10L,20L));
        when(requests.isOnsiteInvoice(1)).thenReturn(true);
        var invoice=mock(InvoiceResponse.class); when(invoice.status()).thenReturn("ISSUED");
        when(invoices.detail(10,1,false)).thenReturn(invoice);
        when(payments.balances(1)).thenReturn(List.of(new LineBalance(2,1,"CLS","CANCELLED",BigDecimal.valueOf(500000),BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO)));
        var guidance=checkout.printPayment(1);
        assertEquals("NOT_PAYABLE",guidance.qrStatus());
        assertEquals(BigDecimal.ZERO,guidance.outstandingAmount());
        assertNull(guidance.qrCodeData());
        verifyNoInteractions(gateway);
    }
}
