package com.suncare.clinic.modules.appointment.repository;

import com.suncare.clinic.modules.appointment.dto.OnlineBookingStatusResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingStatusResponse.Appointment;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingStatusResponse.Refund;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OnlineBookingStatusRepository {
    private final JdbcTemplate jdbc;

    public OnlineBookingStatusRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Snapshot find(long patientId, String holdCode) {
        return jdbc.query("""
                SELECT h.code, h.expires_at, h.quoted_amount, i.id invoice_id, i.code invoice_code,
                    CASE WHEN h.status='ACTIVE' AND h.expires_at<=SYSUTCDATETIME() THEN 'EXPIRED'
                         ELSE h.status END hold_status,
                    COALESCE(req.status,'NOT_STARTED') payment_status,
                    CASE WHEN req.merchant_request_key LIKE 'DEMO-%' THEN 1 ELSE 0 END demo_payment,
                    a.code appointment_code,
                    a.status appointment_status, refund.code refund_code, refund.amount refund_amount,
                    refund.status refund_status
                FROM dbo.BookingHold h JOIN dbo.Invoice i ON i.hold_id=h.id AND i.patient_id=h.patient_id
                LEFT JOIN dbo.Appointment a ON a.hold_id=h.id AND a.patient_id=h.patient_id
                OUTER APPLY (SELECT TOP (1) status, merchant_request_key FROM dbo.PaymentRequest
                    WHERE invoice_id=i.id AND provider='MOMO' ORDER BY id DESC) req
                LEFT JOIN dbo.Payment p ON p.invoice_id=i.id AND p.method='MOMO'
                LEFT JOIN dbo.RefundRequest refund ON refund.payment_id=p.id
                WHERE h.patient_id=? AND h.code=?
                ORDER BY refund.id
                """, rs -> {
            if (!rs.next()) return null;
            long invoiceId = rs.getLong("invoice_id");
            String code = rs.getString("appointment_code");
            Appointment appointment = code == null ? null : new Appointment(code, rs.getString("appointment_status"));
            var refunds = new ArrayList<Refund>();
            var status = new OnlineBookingStatusResponse(rs.getString("code"), rs.getString("hold_status"),
                    rs.getObject("expires_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                    rs.getString("invoice_code"), rs.getBigDecimal("quoted_amount").toPlainString(),
                    rs.getString("payment_status"), rs.getBoolean("demo_payment"), appointment, refunds);
            do {
                String refundCode = rs.getString("refund_code");
                if (refundCode != null) {
                    refunds.add(new Refund(refundCode, rs.getString("refund_status"),
                            rs.getBigDecimal("refund_amount").toPlainString()));
                }
            } while (rs.next());
            return new Snapshot(invoiceId, status);
        }, patientId, holdCode);
    }

    public record Snapshot(long invoiceId, OnlineBookingStatusResponse status) {}
}
