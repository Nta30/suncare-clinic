# Hóa đơn trực tiếp và QR MoMo — R03.b

Hợp đồng hiện hành trên nhánh refactor/onsite-only, 2026-12-04. CASH và MoMo phục vụ hóa đơn Encounter trực tiếp/CLS; không xác nhận booking hoặc tạo hoàn tiền. Không thay chứng từ phát hành, giá snapshot, số tiền thực thu và phân bổ. Kết quả kiểm chứng thực tế nằm trong PROGRESS.md.

## Endpoint và quyền

| Method | URL | Quyền / tác dụng |
|---|---|---|
| GET | `/api/doctor/encounters/{encounterId}/invoices/{invoiceId}/print-detail` | DOCTOR phụ trách, đúng Encounter/Invoice; đọc snapshot, phòng thực hiện và hướng dẫn thanh toán hiện tại |
| POST | `/api/doctor/encounters/{encounterId}/invoices/{invoiceId}/momo-checkout` | DOCTOR phụ trách; chuẩn bị PaymentRequest/QR, không thu tiền hoặc đối soát thủ công |
| GET | `/api/cashier/invoices/{invoiceId}/print-detail` | CASHIER; đọc bản in hóa đơn trực tiếp |
| POST | `/api/cashier/invoices/{invoiceId}/momo-checkout` | CASHIER; chuẩn bị QR cùng luồng invoice với bác sĩ |
| POST | `/api/cashier/invoices/{invoiceId}/momo-reconciliation` | CASHIER; đối soát mọi request invoice theo thứ tự, kết quả request mới nhất không đại diện số dư cả hóa đơn |
| POST | `/api/payments/momo/ipn` | Public callback có xác minh chữ ký/merchant/request/transaction; không được client coi QR/redirect là đã thu |

GET không tạo request, không gọi MoMo và không ghi Payment. Chuẩn bị QR chỉ cho invoice ISSUED/ONSITE, Appointment BOOKED, Encounter IN_PROGRESS/WAITING_CLS, có khoản phải thu và chỉ định còn hợp lệ. Kiểm owner của bác sĩ ở cả hai transaction trước/sau provider call; không giữ transaction khi gọi MoMo. Đọc/in chứng từ cũ được giữ theo quyền dù đã hoàn tất; khi không đủ điều kiện thu không trả QR hoạt động.

401 chưa đăng nhập,403 sai role/role bị thu hồi,404 sai owner/Encounter/Invoice hoặc nguồn online.409 gồm INVOICE_NOT_PAYABLE/INVOICE_NO_BALANCE/CLINICAL_ORDER_NOT_PAYABLE/MOMO_RECONCILIATION_REQUIRED.503 MOMO_NOT_CONFIGURED; lỗi provider được trả theo adapter hiện hành. Không thêm quyền hoàn hoặc quyền sửa bệnh án cho CASHIER.

R07.b.2 (2026-12-05): Backend xác định nguồn bằng Invoice → Encounter → Appointment.visit_mode=ONSITE, không đọc Invoice.hold_id. Tra theo mã, số dư/chi tiết, bản in, CASH và checkout không nhận hóa đơn thiếu nguồn trực tiếp; CASH trả404 INVOICE_NOT_FOUND thay lỗi riêng ONLINE_HOLD_CASH_NOT_ALLOWED cũ. Không đưa holdId vào hợp đồng API hoặc xóa dữ liệu hold lịch sử. Khi đã có PaymentEvent được xác minh của hóa đơn nguồn không đủ điều kiện, settlement vẫn lưu Payment bằng số thực thu, chống trùng, không phân bổ, giữ Event REVIEW và không xác nhận booking/tạo hoàn tiền. Đây không phải quyền cho client tạo checkout mới trên hóa đơn ấy.

## Dữ liệu QR trên bản in

print-detail giữ các field invoice/patientCode/encounterCode/rooms và thêm:

```json
{
  "payment": {
    "outstandingAmount": 500000,
    "qrStatus": "READY",
    "requestKey": "SC-example",
    "qrCodeData": "provider QR payload",
    "expiresAt": "2026-12-04T09:05:00Z"
  }
}
```

Số tiền JSON là số nguyên đồng; API client giữ nguyên chữ số bằng reviver, không tính tiền bằng float. qrStatus là hướng dẫn sử dụng QR, không phải kết quả thanh toán:

- READY: request còn hạn, amount đúng số dư, nguồn/CLS còn đủ điều kiện, QR provider có dữ liệu.
- MISSING: chưa có request hoặc provider chưa trả QR sử dụng được; không tự tạo QR từ mã hóa đơn/DEMO/payUrl thay provider payload.
- EXPIRED: request hết hạn; STALE: amount lệch số dư hoặc request DEMO legacy. Không trả qrCodeData, giữ request/chứng cứ cũ, thu ngân đối soát trước khi cấp yêu cầu mới.
- PAID: invoice ISSUED còn dòng ACTIVE và không còn phải thu, không trả QR. NOT_PAYABLE: chứng từ/trạng thái/CLS không cho thu hoặc không còn dòng ACTIVE, không trả QR; không gọi hóa đơn chỉ còn dòng hủy chưa thu là đã thanh toán.

POST chuẩn bị giữ CheckoutResponse requestKey/amount/expiresAt/payUrl/qrCodeData tương thích hiện tại, nhưng UI invoice không mở redirect hoặc nút tự xác nhận thanh toán. Request đã publish được dùng lại khi hợp lệ; timeout retry cùng định danh, không sửa amount/QR của request cũ. Nếu CASH thay số dư trong lúc provider call, kiểm lại dưới khóa trước publish, không trả link/QR cũ. Provider không cấp QR thì hiển thị chưa khả dụng, không giả thành QR thanh toán thành công.

Web hiển thị QR/số tiền/hạn trên bản in, giữ nội dung tài chính snapshot và tách số dư hiện tại. Đọc lại print-detail trước nút In; chờ font/ảnh QR, ẩn QR hết hạn theo đồng hồ hiển thị. Bản giấy không tự cập nhật sau in: ghi hạn và cảnh báo không quét khi đã thu hoặc đổi số dư. Backend vẫn chặn phân bổ vượt phải thu và giữ tiền muộn/thừa đã xác minh theo R01.policy. QR/paper không chứa chẩn đoán/triệu chứng/token đăng nhập; không nhúng raw callback hay secret.

Đã bỏ caller cashier-demo-scan, scanOnlineDemo nhánh cashier và permitAll demo cashier. Các component/caller online khác, cấu hình online-demo và module refund ngoài luồng invoice còn thuộc các bước làm sạch sau; không tuyên bố toàn repo đã sạch. Schema thử V28 đủ QR, giữ nguyên migration và dữ liệu lịch sử.

## Kiểm chứng và điều kiện dịch vụ

SQL Server thật kiểm quyền, request retry/concurrency/rollback, CASH trong lúc provider call, QR lưu/đọc, expiry/stale/paid không trả QR; browser dùng API thật và provider spy để kiểm giao diện/PDF. Không có bằng chứng thanh toán Sandbox thật từ các kiểm thử này. Cấu hình merchant/secret trong env hoặc file ignored, IPN HTTPS do provider truy cập được; không ghi credential vào tài liệu.

Đối chiếu [MoMo captureWallet](https://developers.momo.vn/v3/docs/payment/api/wallet/onetime/) ngày2026-12-04: qrCodeUrl là dữ liệu tạo QR, có thể dùng trên bản in; môi trường production cần quyền provider cho các field tương ứng. Mã hiện tại vẫn giới hạn Sandbox; không mở production trong R03.b. AT12–13/AT22/AT43 chỉ có bằng chứng phần đã chạy, không tự đánh dấu toàn bộ AT hoặc P31/P32/P42 DONE.
