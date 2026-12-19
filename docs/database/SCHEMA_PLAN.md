## V31 — quên mật khẩu Patient/Staff trừ SYSTEM_ADMIN, 2026-12-07

Triển khai sau đó cùng ngày: DDL V31 đã áp dụng riêng vào127.0.0.1:1433/SuncareClinic theo yêu cầu hoàn tất chức năng và bỏ kiểm thử của người dùng. Transaction/DB guard đạt, metadata11 cột/4 index; không migrate DB thử, không dùng Flyway hoặc ghi history giả. flyway_schema_history vẫn rỗng từ trước nên không bật Flyway trên schema hiện hữu; cần task riêng xác minh provenance/baseline. Chưa nghiệm thu SMTP/reset/race/rollback.

- Thêm PasswordResetChallenge độc lập, FK nullable Account, UUID challenge và HMAC OTP/login/email/IP; snapshot Account.version, số lần nhập sai, hạn10 phút và consumed_at. Cấp challenge giả khi tài khoản/email/admin không đủ điều kiện để trả cùng cấu trúc; không ghi email/login/IP hoặc OTP thô. Rate index theo login/IP/time; không sửa dữ liệu hoặc migration cũ.
- Source/DDL V31 được giữ nguyên; không tự bật Flyway/repair/reset. Cần kiểm transaction/race/rollback khi người dùng cho phép kiểm thử trở lại. Các con số tổng bảng lịch sử không thay bằng chứng metadata deployment riêng ở trên.

## Ảnh CLS mới trên Cloudinary — quyết định2026-12-07

- Thay quyết định SQL-only: ghi mới FileObject với IMAGE/authenticated/MEDICAL, public_id/url khác NULL, binary_data NULL, sha256/byte_size của ảnh đã chuẩn hóa; ResultAttachment giữ nguyên. V25 đã hỗ trợ nhánh này nên không thêm migration, không sửa CHECK hoặc dữ liệu cũ.
- Ảnh database cũ vẫn đọc qua API. Không DROP cột binary_data hoặc tự di chuyển ảnh hiện hữu; các mô tả ảnh SQL dưới đây là lịch sử triển khai V25.
- Ghi audit intent trước provider; attach/receipt/version cùng transaction sau upload. Xóa remote giữ metadata QUARANTINED không còn liên kết cho đến khi xác nhận destroy ngoài transaction; lỗi provider/commit giữ audit/metadata để đối soát thủ công, chưa bật job dọn.

## V30 — SePay/VietQR cho hóa đơn ONSITE, 2026-12-06

- Mở rộng CHECK provider của PaymentRequest/PaymentEvent và method của Payment để thêm SEPAY, giữ nguyên CASH/MOMO và dữ liệu lịch sử. Tái dùng request/event/receipt/allocation cùng unique key hiện hữu, không thêm bảng hoặc sửa migration cũ.
- ClinicalQueueEntry.checked_in_by cho phép NULL cho hàng chờ WAITING do SYSTEM tạo sau thanh toán SePay; FK giữ nguyên, không giả account check-in. accepted_by vẫn NULL đến khi LAB tiếp nhận thật, cập nhật chính queue đó. Unique active queue/order tiếp tục áp dụng.
- PaymentRequest SEPAY dùng merchant key `SEPAY:<TEST|LIVE>:<invoiceId>`, reference ổn định và snapshot người nhận/prefix trong checkout_reference; expires_at giá trị tối đa chỉ để tương thích schema, không dùng như hạn thanh toán SePay. Số tiền QR đọc công nợ hiện tại, không ghi đè amount snapshot.
- Phạm vi kiểm thử chỉ SuncareClinicMigrationTest; cấu hình và bằng chứng tại [SEPAY_SETUP](../implementation/SEPAY_SETUP.md) và [PROGRESS](../implementation/PROGRESS.md). Chưa áp dụng migration vào DB chính.

## P14.c.2 — Consumer ACTIVE và lệnh nháp, 2026-12-05

> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


Không thêm/sửa migration trong c.2; DB thử V29/checksum633538076 giữ nguyên. Source Backend đã lọc ACTIVE cho search/booking/lịch bác sĩ/LAB assignments/onDuty và kiểm xung đột/count của lịch; JOIN lịch sử Appointment/EMR giữ nguyên. API nháp mới cho phép CANCELLED có version/receipt/audit; API PUBLISHED replacement vẫn chưa mở. X chỉ cấu hình khi gọi Room API có quyền, không backfill; hậu kiểm0 phòng cũ có X. Các ghi chú c.1 “consumer chưa lọc” dưới đây là snapshot tại thời điểm c.1, được c.2 thay cho phần source đã triển khai; không tuyên bố deploy DB chính hoặc hoàn tất UI. Kết quả69 test bộ chính +1 SQL IT consumer và hash64 bảng tại PROGRESS.

## P14.c.1 — V29 nền phân lịch đã áp dụng DB thử, 2026-12-05

- Migration `V29__add_staff_scheduling_foundation.sql`, checksum **633538076**; SuncareClinicMigrationTest từ V28→V29, history29 success,63 bảng nghiệp vụ giữ nguyên. Chỉ DB thử, không áp dụng DB chính. V1–V28 được Flyway đối chiếu checksum và history trước/sau giữ nguyên, không reset/repair.
- Room.max_concurrent_staff INT NULL, không DEFAULT/backfill; CHECK dương và CONSULTATION chỉ1 nếu đã cấu hình. Tất cả7 phòng cũ vẫn NULL. WorkSchedule thêm cancelled_at/by/reason + FK Account, mở CHECK status CANCELLED và yêu cầu đủ metadata/lý do không trắng, không có published metadata khi CANCELLED. Không tự hủy đợt cũ.
- WorkAssignment thêm status ACTIVE mặc định cho dữ liệu/INSERT cũ, metadata hủy/FK Account và replaces_assignment_id. CHECK ACTIVE/CANCELLED và metadata, cấm tự thay chính mình; FK composite `(replaces_assignment_id,schedule_id)` giữ cùng đợt, unique filtered predecessor chỉ một successor. Không cascade/xóa lịch sử, không thay FK Appointment/Payment. Parent phải CANCELLED/không phụ thuộc và chống chu trình dài do service kiểm trong P14.c.2/f, không tuyên bố FK tự kiểm mọi nghiệp vụ.
- StaffSchedulingMigrationIT1/1 đạt: migrate/validate/replay0, history28 cũ khớp, hash toàn bộ cột gốc của63 bảng (kể cả rowversion/chứng cứ tài chính) trước/sau khớp;6 CHECK/3 FK enabled/trusted và unique filtered đạt. Fixture rollback kiểm X hợp lệ/0/âm/CONSULTATION>1, status sai/metadata hủy thiếu, hủy nháp quá khứ hợp lệ, giữ predecessor, orphan/self/cross-schedule/duplicate successor bị chặn. Hồi quy52/52 gồm29 default +23 SQL IT đạt; chi tiết/lệnh tại PROGRESS.
- Lượt đầu test validate pending dừng trước DDL; lượt áp dụng đầu bị SQL Server compile cột mới cùng batch, Flyway rollback sạch. V29 chưa áp dụng thành công lúc đó nên được bổ sung GO, sau đó áp dụng/validate thành công; checksum trên là bản cuối đã áp dụng, không sửa tiếp. Không có failed history tồn tại.
- **Chỉ nền schema:** chưa mở API CANCELLED/replacement/X hay lọc ACTIVE trong consumer; dữ liệu hiện hữu vẫn ACTIVE để tương thích runtime. Cập nhật consumer và API đồng bộ trước cho ghi trạng thái mới. Peak X/concurrency/giảm X/version đợt/idempotency/cảnh báo G2/audit command là bước API, không CHECK thời gian/trigger hay TEST mode. R07 contraction preflight có manifest V28 vẫn là công cụ cho V28, không dùng để chứng nhận V29 hoặc sửa manifest chỉ để qua gate.

## P14.a/b — Thiết kế dữ liệu phân lịch đích, 2026-12-05 (snapshot trước V29)

Theo [hợp đồng phân lịch](../implementation/STAFF_SCHEDULING_CONTRACT.md) mục3: dự kiến Room.max_concurrent_staff int dương (NULL chuyển tiếp = chưa cấu hình, không default/backfill tự đặt); WorkSchedule bổ sung CANCELLED/cancel metadata; WorkAssignment bổ sung ACTIVE/CANCELLED và replaces_assignment_id self FK UQ filtered. Giữ rowversion, tăng version đợt khi con đổi; audit/receipt nguyên tử. Chỉ ACTIVE thuộc PUBLISHED được consumer dùng. Không thay FK Appointment, snapshot tiền/bệnh án, không sửa/xóa migration đã áp dụng. Không ấn định số migration trước kiểm lại version còn trống; tách khỏi contraction R07.

Index phòng–thời gian và staff–thời gian đối chiếu IX_WorkAssignment_staff_time/V11 và execution plan; không unique room/shift vì LAB nhiều staff, CONSULTATION tối đa1 bác sĩ kiểm theo khoảng thời gian. max_concurrent_staff có CHECK dương và CONSULTATION chỉ1 khi đã cấu hình, NULL chuyển tiếp chưa cấu hình, không default/backfill tự đặt. G1–G3 đã chốt: quản lý phòng nhập X, chặn cấu hình/giảm X vượt đỉnh phần tương lai PUBLISHED (gồm phần còn lại ca đang diễn ra), không lấy lịch đã kết thúc để cấm giảm X, không tự sửa/hủy lịch. G2 không dùng CHECK/trigger chặn phân lịch quá khứ hoặc ca đã bắt đầu/kết thúc; cảnh báo/xác nhận ở command, vẫn transaction/khóa và SQL IT thật cho X/phụ thuộc. Không TEST mode. Chưa migration hoặc kiểm live DB trong P14.b.

## R07.b.3 — Preflight dữ liệu có thể chạy lại, 2026-12-05

Hai file mới: [ONSITE_CONTRACTION_PREFLIGHT.sql](ONSITE_CONTRACTION_PREFLIGHT.sql) và [Test-OnsiteContraction.ps1](Test-OnsiteContraction.ps1). Đây là công cụ vận hành chỉ đọc trong docs, không nằm trong db/migration, không được gọi từ API hoặc tự chạy lúc ứng dụng khởi động. Không cấp quyền quản trị/ngoại lệ tài chính mới.

Từ backend/, Java/Spring không cần chạy cho preflight:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ../docs/database/Test-OnsiteContraction.ps1
```

Runner dùng Windows integrated authentication, mặc định server127.0.0.1,1433 và chỉ kết nối SuncareClinicMigrationTest. Có thể chỉ định -Server cho instance thử khác; tên DB cố định. SQL tự kiểm DB_NAME, history28 dòng thành công và manifest checksum V1–V28 theo source; bất kỳ lỗi quyền/kết nối/schema cũng làm runner thất bại, không trả trạng thái thành công giả. Không chuyển chuỗi kết nối/secret lên chat hoặc kết nối DB chính để thử guard.

| Kết quả | Ý nghĩa và cách xử lý |
|---|---|
| 51000 CONTRACTION_WRONG_DATABASE | Sai DB; dừng trước truy vấn history/metric nghiệp vụ |
| 51001 CONTRACTION_HISTORY_NOT_V28 | History không còn baseline28 thành công; dừng rà soát, không baseline/repair để bỏ qua |
| 51002 CONTRACTION_CHECKSUM_MISMATCH | Manifest source/history không khớp; dừng, không sửa checksum migration đã áp dụng |
| 51003 CONTRACTION_DATA_BLOCKED | Có metric BLOCK khác0; giữ nguyên dữ liệu và xử lý retention riêng, không tự đóng/hủy/xóa |
| DATA_GATE_CLEAR, exit0 | Chỉ xác nhận kiểm tra dữ liệu này thành công; mọi dòng vẫn migration_authorized=false. Chưa cho phép DDL/migration hoặc bỏ phép tính net trên DB khác |

SQL dùng SELECT/COUNT_BIG, biến JSON cục bộ/OPENJSON và THROW; không ghi bảng tạm, cập nhật dữ liệu, sửa history hoặc tạo đối tượng SQL. Kết quả chỉ gồm tên metric/policy/số dòng/finding, không trả định danh/nội dung bệnh nhân hay payload thanh toán.

BLOCK bao gồm toàn bộ7 bảng chuyên biệt, source Appointment/Invoice cũ hoặc không hợp lệ, Room/WorkAssignment/ServicePrice ONLINE, InvoiceLine có BOOKING_EXPIRED/APPOINTMENT_CANCELLED và mọi symptom_progression khác NULL (kể cả chuỗi rỗng, không tự coi là có thể mất). Những dữ liệu này chưa có nơi chuyển được phê duyệt.

KEEP chỉ thống kê PrevisitResponse, Invoice, PaymentRequest, Event, Payment, Allocation, request CREATED/PENDING, event RECEIVED/REVIEW và Payment còn phần chưa phân bổ. Chúng không phải dữ liệu phải xóa. Invoice nguồn trực tiếp được giữ ngay cả khi còn phải thu; QR đang chờ hoặc chứng cứ chưa đối soát không tự tạo yêu cầu hoàn/ngoại lệ. Legacy hold/online đã có sẽ bị chặn bởi các metric nguồn/bảng chuyên biệt, không lợi dụng KEEP để bỏ qua retention.

ContractionPreflightIT kiểm chính script được vận hành này trên DB thử bằng dữ liệu giả trong transaction rollback. Test checksum sai thay manifest trong chuỗi SQL ở bộ nhớ, không chỉnh history thực tế. Các fixture online/video/hoàn chỉ mô tả dữ liệu cũ để chứng minh gate chặn, không mở lại workflow. Kết quả thực thi và giới hạn xem PROGRESS.md.

**R07.b.3.a — bảo toàn session SQL:** script không đặt `SET NOCOUNT ON`. Đây là tùy chọn session, không được khôi phục bằng rollback transaction; khi test chạy script trên connection JDBC dùng chung, nó có thể làm mất affected-row count mà `InvoiceService.issue()` kiểm tra, gây `INVOICE_CHANGED` dù request giữ đúng version. Script chỉ đọc nên không cần thay tùy chọn này. Test kiểm `@@OPTIONS` trước/sau cả nhánh thành công và THROW, đồng thời chạy preflight rồi phát hành hóa đơn trên cùng connection trong transaction rollback. Giữ nguyên kiểm tra version/affected-row count của ứng dụng; không sửa nghiệp vụ để né lỗi fixture. Runner độc lập vẫn đóng connection sau khi đọc.

**Gate này chưa kiểm hoặc thay thế:** toàn bộ schema diff/FK/index/view/dynamic SQL, caller/JAR/test sạch, backup/restore/diễn tập rollback, checksum source package ở lần apply tương lai, quyền deploy hoặc writer/provider/job đã dừng. SELECT hiện dùng isolation sẵn có, không bảo đảm snapshot nhất quán khi writer vẫn chạy; cần dừng writer và recheck ngay trong transaction của migration sau này. Phiên bản manifest cố định cho V28; sau contraction không dùng script này để chứng nhận schema mới hoặc tự cập nhật manifest cho qua. Các kế hoạch R07.b.1 bên dưới vẫn còn hiệu lực.

## R07.b.2 — Đã chuyển caller Invoice.hold_id, 2026-12-05

CashPaymentRepository.Source chỉ còn encounterId/appointmentId; SELECT nguồn giữ Invoice nhưng chỉ trả appointmentId khi JOIN đúng ONSITE. CASH/print/checkout kiểm đủ hai ID, MoMo settlement còn kiểm isOnsiteInvoice/isPayableInvoice. CashierWorkspaceRepository.SOURCE và tìm mã hóa đơn dùng Appointment trực tiếp thay hold_id. Không còn holdId/hold_id trong backend/src/main/java sau lượt này; các fixture lịch sử V28 còn giữ để kiểm nguồn không hợp lệ. Runtime vẫn tương thích V28, chưa DROP cột hoặc sửa migration. Truy vấn chi hoàn/net accounting giữ nguyên; mục phụ thuộc R07.b.1 dưới đây là snapshot trước thay đổi này, không còn là caller chưa xử lý đối với riêng hold_id. Bằng chứng test và giới hạn ở PROGRESS.md.

## R07.b.1 — Thiết kế retention và schema đích, 2026-12-05

Đây là quyết định kỹ thuật/đề xuất triển khai trên DB thử, **chưa là migration hoặc quyền áp dụng lên DB chính**. Không mặc định DB chính trống giống DB thử. Các mục R07.a/R03 bên dưới là bằng chứng lịch sử.

### Preflight vừa kiểm bằng thao tác chỉ đọc

- Nhánh refactor/onsite-only, HEAD74d8b49, staging rỗng; DB_NAME guard đúng SuncareClinicMigrationTest. Dùng .NET SqlClient, SELECT metadata/COUNT/hash, không mở Spring hoặc chạy Flyway. Artifact ignored: backend/target/r07b1-preflight.ps1 và r07b1-{history,counts,inbound,checks,indexes,sql_dependencies,online,settings,permissions}.csv.
- 63 bảng nghiệp vụ và flyway_schema_history. History V1–V28 success28/28, CRC32 source khớp28/28; kiểm độc lập UTF-8 bỏ BOM, từng dòng không newline, không gọi Flyway validate/repair. V29 chưa tồn tại trong source; phải kiểm số trống lại khi viết.
- COUNT_BIG trong snapshot xác nhận0 ở cả7 bảng chuyên biệt OnlineSlot, BookingHold, SlotReservation, VideoSession, VideoParticipation, RefundRequest, Refund; Appointment/Encounter/PrevisitResponse/Invoice/InvoiceLine/PaymentRequest/PaymentEvent/Payment/PaymentAllocation/FileObject cũng0. Do đó DB thử không có booking chờ, event chưa xử lý, tiền muộn, tiền thừa/chưa phân bổ hoặc khoản chi hoàn cần chuyển ở thời điểm này. Không suy điều này cho môi trường khác.
- Không có Appointment.visit_mode/WorkAssignment.mode/ServicePrice.visit_mode/Room.room_type ONLINE, không Invoice.hold_id khác NULL. SystemSetting0 dòng; REFUND_PROCESS còn1 permission và1 RolePermission. Không xóa CASHIER hoặc các quyền thu tiền.
- Có8 FK inbound tới nhóm cần bỏ: Appointment.hold_id, Invoice.hold_id, SlotReservation.hold_id → BookingHold; Appointment.online_slot_id, BookingHold.slot_id, SlotReservation.slot_id → OnlineSlot; Refund.request_id → RefundRequest; VideoParticipation.session_id → VideoSession. Đây chưa phải toàn bộ FK outbound của7 bảng: khi drop bảng phải đối chiếu FK tới Patient/Account/WorkAssignment/ServicePrice/Payment/PaymentAllocation/FileObject trong V5/V9/V10 và sys.foreign_keys.
- sys.sql_expression_dependencies trả21 dòng liên quan, là CHECK/index filter phụ thuộc nội bộ của7 bảng (không phát hiện consumer view/procedure/function/trigger ngoài nhóm trong kết quả này). Query này không phát hiện dynamic SQL hoặc SQL trong Java; danh sách caller dưới đây vẫn là gate bắt buộc.
- Snapshot chỉ đọc r07b1-data-readonly.txt gồm hash/count63 bảng và28 dòng history khớp r07c2-data-after.txt; không thay dữ liệu từ sau R07.c.2. Không truy vấn DB chính hoặc xuất nội dung bệnh nhân.

### Phương án đơn giản nhất: contract có điều kiện, không thêm kho lịch sử vào runtime

**Đề xuất mặc định cho DB thử hiện tại:** migration tiến, bỏ7 bảng khi tất cả đều trống, không tạo bảng archive/view giả hoặc module hoàn tiền/ngoại lệ mới. Không cần di chuyển dữ liệu đang không tồn tại. Sau khi hoàn tất các gate dưới đây, số bảng nghiệp vụ dự kiến56 (=63−7), không gồm Flyway history; chưa thay assertion kết nối chỉ để khớp số này.

**Nếu môi trường bất kỳ có lịch sử:** migration THROW trước DDL, giữ nguyên DB và code đang phục vụ dữ liệu đó. Không tự xóa, đóng RefundRequest, gán online thành onsite, tạo Encounter giả cho invoice hold hoặc sửa Allocation để che phần tiền đã chi/thừa. Không có chính sách tự mất hiệu lực chứng cứ sau một số ngày được tự đặt.

Phương án lưu giữ khi có dữ liệu cần chủ dự án chốt riêng dựa trên preflight môi trường ấy: ưu tiên giữ DB cũ bất biến để truy xuất hạn chế bằng công cụ quản trị, với backup có checksum và diễn tập restore; không mở lại API hoàn tiền/online. **Backup đơn thuần hoặc bản sao không có phương thức truy xuất/đối chiếu không đủ để cho phép DROP.** Nếu chứng từ lịch sử vẫn cần tính số dư hoặc còn giao dịch có thể nhận tiền muộn thì chưa được chuyển chúng ra khỏi runtime bằng phương án này. Khi đó giữ schema hiện tại và các truy vấn đọc net; phân tích chuyển dữ liệu riêng, chưa chốt tự động copy/rename sang schema archive. Không sửa net accounting chỉ để đạt mục tiêu ít bảng.

### Hợp đồng schema đích có điều kiện

| Đối tượng | Thiết kế đích / gate dữ liệu |
|---|---|
| OnlineSlot, BookingHold, SlotReservation, VideoSession, VideoParticipation, RefundRequest, Refund | REMOVE sau khi trống hoàn toàn và hết caller runtime/test. Với dữ liệu khác0: dừng; không DELETE trong migration để làm điều kiện đúng |
| Appointment | Giữ bảng, định danh/giá/snapshot/event; bỏ hold_id và online_slot_id cùng FK_Appointment_hold_id/online_slot_id, UX_Appointment_hold_id/online_slot_active. Thay CK_Appointment_visit_source thành ONSITE và onsite_assignment_id bắt buộc; giữ visit_mode làm metadata tương thích, không xóa discriminator hàng loạt |
| Invoice | Giữ toàn bộ chứng từ/line; bỏ hold_id/FK_Invoice_hold_id/UX_Invoice_hold_id/CK_Invoice_source_xor sau khi không còn source hold và encounter_id NULL. Đích encounter_id NOT NULL/FK cũ còn nguyên; không tái tính giá hoặc tổng từ danh mục hiện tại |
| Room/WorkAssignment/ServicePrice | CK_Room_type chỉ CONSULTATION/LAB; CK_WorkAssignment_mode giữ nhánh ONSITE/LAB và ràng buộc phòng/ca/chuyên khoa/sức chứa hiện hành; CK_ServicePrice_visit_mode giữ NULL cho CLS và ONSITE cho giá khám. Giữ index day/mode/specialty/shift, metadata đang dùng và lịch công bố, không bỏ mode vì LAB cần phân biệt |
| InvoiceLine | Giữ ORDER_CANCELLED/ORDER_EXPIRED và cancellation CHECK. Chỉ bỏ BOOKING_EXPIRED/APPOINTMENT_CANCELLED khỏi CK_InvoiceLine_cancel_reason khi không có dòng lịch sử dùng chúng; không đổi trạng thái dòng ACTIVE của CLS đã trả nhưng hết hạn |
| PrevisitResponse | KEEP appointment_id/symptoms/submitted_at/submitted_by, FK/UQ và lịch sử trực tiếp. V28 symptom_progression không còn caller Java: chỉ bỏ cột khi NULL ở mọi dòng và không còn caller/test; nếu có nội dung thì dừng để chốt giữ/chuyển, không suy rằng mọi previsit là online |
| PaymentRequest/Event/Payment/Allocation | KEEP toàn bộ id, FK/unique/idempotency, request/provider reference, qr_code_data V27, chữ ký/chứng cứ đã lọc, số thực thu và phần chưa phân bổ; không xóa theo trạng thái EXPIRED/FAILED/REVIEW. Request QR trực tiếp đang chờ không phải dữ liệu phải xóa |
| SystemSetting/Permission | Bỏ ONLINE_HOLD_SECONDS và thu hẹp CK_SystemSetting_known_key; giữ CLS_VALIDITY_DAYS theo tương thích hiện hành. Gỡ RolePermission của REFUND_PROCESS trước Permission khi không còn consumer; không sửa migration seed đã áp dụng hoặc role CASHIER |
| FileObject và EMR/Clinical | KEEP binary_data V25, Cloudinary URL/public_id, attachment/version/FK/chứng từ. Không xóa file theo việc bỏ Refund.evidence_file_id; không thay deadline legacy hoặc dữ liệu kết quả |

### Những caller phải chuyển trước DDL

| File/method hiện tại | Việc cần làm và cách giữ tính đúng |
|---|---|
| CashPaymentRepository.source/Source | Còn SELECT i.hold_id và record holdId. Chuyển sang source Encounter/Appointment trực tiếp; nguồn không hợp lệ vẫn bị từ chối, không chỉ bỏ guard để nhận invoice cũ |
| CashPaymentService.collect, InvoiceService.source, MomoInvoiceCheckoutService, MomoSettlementService | Còn source.holdId(); thay bằng kiểm source hợp lệ + isOnsiteInvoice/isPayableInvoice và khóa theo thứ tự cũ. MoMo xác minh nguồn không phân bổ được vẫn lưu thực thu/Event đúng R01, không biến tiền muộn thành booking |
| CashierWorkspaceRepository.SOURCE | Còn i.hold_id IS NULL; thay bằng JOIN nguồn trực tiếp đã xác minh. Giữ lọc vai trò, tổng trước JOIN và ngày Việt Nam |
| CashPaymentRepository.balances, InvoiceRepository, CashierWorkspaceRepository | Còn SUM Refund qua RefundRequest, trả LineBalance.refunded và trừ khoản chi theo refunded_at trong thống kê CASH. Chỉ đơn giản thành phân bổ/thực thu khi triển khai trên DB đã qua gate không có lịch sử hoàn; môi trường có chi hoàn tiếp tục dùng phép tính net, không trả0 giả |
| EncounterRepository.billingSettled, ClinicalOrderRepository, LabWorkspaceRepository | Còn trừ Refund để xét đủ tiền/READY/complete. Cần chuyển đồng bộ với ba repository billing; không để Web/LAB/bác sĩ nhìn các số dư khác nhau |
| InvoiceBalanceResponse.LineBalance.refunded và caller | Chốt bỏ trường lịch sử khỏi hợp đồng đích cùng SQL/test nếu đủ gate; tìm hiện tại không thấy consumer `refunded` trong frontend/src hoặc Android main nên chưa có bằng chứng cần sửa UI cho riêng trường này. Giá trị0 chỉ đúng khi đã chứng minh không có chi hoàn, không dùng DTO để che lịch sử |
| OnsiteAppointmentBookingIT và các IT kế thừa/AndroidOnsiteFixture | Fixture cleanup và test cũ còn trực tiếp tham chiếu hold/refund/video. Chuyển fixture theo schema đích và tách test lịch sử; giữ bằng chứng cũ, không chạy test tạo online/refund trên schema mới hoặc lặng lẽ skip để báo toàn suite đạt |

### Thứ tự thực hiện và gate nghiệm thu

1. R07.b.2: gỡ phụ thuộc Invoice.hold_id trong source/thu tiền/MoMo và workspace, vẫn chạy được trên V28; negative invoice không có Encounter phải còn bị chặn, MoMo giữ chứng cứ thực thu. Chưa đổi truy vấn Refund hoặc chạy DDL.
2. Chuẩn bị đồng bộ SQL đọc tiền lịch sử/DTO/caller/test cho schema mới và gate triển khai. Không khởi động bản code bỏ net-refund trên môi trường chưa preflight; giữ release cũ/schema cũ nếu lịch sử không rỗng. Chạy hồi quy legacy net trên V28 trước khi bỏ consumer, có test chứng minh migration từ chối dữ liệu legacy.
3. Viết migration số trống kế tiếp (hiện V29), không sửa V1–V28. Precondition trước mọi DDL: DB/schema/history/CRC đúng,7 bảng0, không source hold/online/dangling Encounter, enum cũ/cột progression không có nội dung, không writer/provider/job ngoài dự kiến. Có dữ liệu không đáp ứng thì THROW, không repair/reset/tự dọn.
4. Thay CHECK/index/FK/cột Appointment và Invoice trước; bỏ SlotReservation → BookingHold → OnlineSlot, VideoParticipation → VideoSession, Refund → RefundRequest; xử lý permission/settings và các CHECK/cột dư. Recheck metadata thực, không hardcode rằng danh sách sơ bộ đã đầy đủ. DDL trong transaction với XACT_ABORT, giữ constraint trusted/validated; xác minh hành vi Flyway SQL Server trên rehearsal trước dùng DB thử.
5. Backup COPY_ONLY/CHECKSUM, VERIFYONLY và restore rehearsal mới riêng biệt bằng WITH MOVE, không WITH REPLACE. Sao lưu source/release/config và hash dữ liệu/metadata; không tái sử dụng snapshot cũ như backup của lần apply mới. Chỉ áp DB thử sau rehearsal đạt và nhiệm vụ riêng cho phép; DB chính cần preflight/ủy quyền riêng.
6. Chứng minh rollback do lỗi DDL không để schema nửa chừng; không tự chạy down migration. Nếu apply đã commit nhưng hậu kiểm hỏng, dừng instance thử, giữ DB lỗi để điều tra và restore backup vào DB mới riêng rồi đổi kết nối được kiểm; không chồng restore lên DB chính.
7. Hậu kiểm: source/package không gọi đối tượng đã bỏ; history cũ CRC nguyên vẹn, migration mới success;56 bảng khi đúng thiết kế không thêm archive; PK/FK/CHECK/index enabled/trusted, DBCC CHECKCONSTRAINTS; COUNT/hash giữ nguyên mọi bảng/cột được bảo toàn, không chỉ tổng bảng. So tổng thực thu/phân bổ/chưa phân bổ và từng snapshot chứng từ. SQL IT transaction/race CASH–MoMo, IPN giả/trùng/muộn/thừa, QR V27, CLS READY/hạn10 ngày/hết hạn, complete, Previsit trực tiếp; Web/Android hồi quy riêng. Kiểm SQL mới trên DB thử, không báo Sandbox/quét QR thật hoặc nghiệm thu nhiều UI chỉ từ build.

**Giới hạn và quyết định còn mở:** chưa thiết kế gói archive cho DB có dữ liệu vì không được truy vấn DB chính trong lượt này và DB thử không có lịch sử. Chốt phương án thử có gate không đồng nghĩa được xóa dữ liệu thực. Không chạy tests/build vì không đổi code hoặc migration; kết quả tests các lượt trước vẫn là lịch sử.

## R03.b — QR bản in sử dụng schema V28 hiện có, 2026-12-04

Không thêm/sửa/chạy DDL. PaymentGuidance trên print-detail là dữ liệu tính từ Invoice/Line, PaymentAllocation và PaymentRequest V9/V27; không có bảng QR/bản in/ngoại lệ mới. Backend kiểm owner và số dư/điều kiện thu trước và sau provider call, không thay snapshot chứng từ hoặc request amount cũ. EXPIRED/STALE/PAID/NOT_PAYABLE không trả QR hoạt động. DB thử vẫnV28,63 bảng; hậu kiểm hash/count63 bảng khớp baseline R07.a.1, không còn fixture tài chính hoặc vi phạm DBCC. Code/SQL/browser/PDF đã kiểm, Sandbox thật còn thiếu môi trường, R03.b IN_PROGRESS tại PROGRESS.md. Các ghi chú QR UI chưa làm trong R07/R03.a bên dưới là snapshot lịch sử; hợp đồng hiện hành ở BILLING_MOMO_API.md. Chưa xác minh/nâng DB chính.

## R07.a.1 — Đồng bộ DB thử đã thực thi, 2026-12-04

Mục này thay thế mốc DB thử V25 trong các snapshot R07.a/R03.a bên dưới. Không suy trạng thái DB chính từ DB thử; không chạy migrationmain hoặc truy vấn dữ liệu DB chính trong lượt này.

- Preflight: DB thử V25,25 checksum khớp,0 failed; không có session/writer thử khác hoặc Java backend đang chạy. Đã kiểm quyền backup/sysadmin và dung lượng ổ C/D. Snapshot SHA-256 source đầu phiên ở artifact ignored `backend/target/r07a1-start-hashes.json`.
- Backup SQL Server `COPY_ONLY,CHECKSUM` thành công tại `C:/Program Files/Microsoft SQL Server/MSSQL16.SQLEXPRESS/MSSQL/Backup/SuncareClinicMigrationTest_R07_20261204_081345.bak`; VERIFYONLY hợp lệ. msdb xác nhận is_copy_only=1/has_backup_checksums=1. Không INIT/FORMAT hoặc ghi đè backup.
- FILELISTONLY xác định logical files SuncareClinicMigrationTest/SuncareClinicMigrationTest_log. Đã RESTORE WITH MOVE/CHECKSUM sang **SuncareClinicR07Rehearsal_20261204_081345**, file vật lý riêng cùng thư mục DATA, không WITH REPLACE; cả DB thử và rehearsal ONLINE. Giữ backup và rehearsal để phục hồi/đối chiếu, không tự xóa.
- Trước migration, số dòng và SHA2_256 JSON theo PK của **63/63 bảng nghiệp vụ** trên rehearsal khớp DB thử. Chỉ lưu hash/count trong artifact, không xuất dữ liệu bệnh nhân. Khi so sau migrate loại đúng3 cột nullable mới khỏi projection; giữ mọi cột cũ gồm rowversion. Không có thay đổi dữ liệu cũ.
- Chạy JAR vừa package bằng Java21/native auth13.4.0, profile migrationtest, explicit cả datasource/Flyway URL sang rehearsal; sau khi hậu kiểm đạt mới chạy lại với SuncareClinicMigrationTest. Toàn28 migration đóng gói khớp bytes source. Dùng `--spring.config.location=classpath:/` để không nạp cấu hình local ngoài dự kiến, target28/validate-on-migrate, non-web, SQL init never, bootstrap/carryover/expiry=false; không bật API hoặc giữ worker chạy nền. Hai lần exit0, validate28 và migrate26→27→28 thành công. Lệnh tương đương runbook R07.a nhưng chạy `java -jar target/backend-0.0.1-SNAPSHOT.jar` thay goal spring-boot:run; log ignored r07a1-rehearsal-migrate.log/r07a1-trial-migrate.log.
- Hậu kiểm trước test: DB thử28/28 CRC khớp,0 failed; V26 uniqueidentifier16byte nullable, V27 nvarchar8000byte nullable, V28 nvarchar4000byte nullable; index26 unique/filter đúng. Dữ liệu63 bảng và1193 dòng metadata cũ (column/index/FK/CHECK/default) khớp trước/sau trên **cả rehearsal và DB thử** khi loại3 cột/index mới. DBCC CHECKCONSTRAINTS rehearsal không báo vi phạm. Không DROP online/refund, không đổi chứng từ/hạn CLS hoặc migration đã có.
- Kiểm thử schema cần thay gate V25 cũ: `MomoOnsitePolicyIT.momoQrSchemaStoresAndReadsCheckoutWithoutRecordingPayment` kiểm kiểu/độ dài/nullable, lưu-đọc QR4000 ký tự qua repository thật, trạng thái PENDING và không phát sinh Payment/Event/RefundRequest. Không gọi provider, không chứng minh QR thanh toán thật hoặc hoàn thành R03.b.

Package28 default PASS; SQL regression125 PASS và1 CASH–hủy bổ sung PASS (126 distinct qua2 lần,0 skip). Hậu kiểm sau test vẫn63/63 hash/count và1193 dòng metadata cũ khớp,0 FK/CHECK disabled/untrusted; DBCC CHECKCONSTRAINTS trial không báo vi phạm. Invoice/PaymentRequest/Event/Payment/Allocation/RefundRequest/Refund trở về0 như trước fixture. Chi tiết selector/log/giới hạn tại PROGRESS.md.

Các lệnh/gate “chưa chạy” trong phần R07.a dưới đây là kế hoạch lịch sử; kết quả thực thi hiện hành là mục này. Không baseline/repair/reset, không sửa code nghiệp vụ hoặc schema đích contract. QR UI/bản in và provider Sandbox vẫn phải nghiệm thu riêng.

## R07.a — Phương án schema DB thử, 2026-12-04 (snapshot trước thực thi R07.a.1)

### Bằng chứng chỉ đọc

Nhánh `refactor/onsite-only`, HEAD `74d8b49`, staging rỗng. Kế thừa R03.a/R01.policy; SC01 là snapshot trước quyết định bỏ hoàn tiền. Phiên này chỉ SELECT metadata/history/COUNT bằng `sqlcmd -S 127.0.0.1,1433 -E -d SuncareClinicMigrationTest -b`; không khởi động Spring, không chạy migration hoặc truy vấn DB chính/nội dung bệnh nhân.

- DB thử: compatibility160, recovery SIMPLE, is_read_only=0. Có63 bảng nghiệp vụ (không tính flyway_schema_history/sysdiagrams);25 migration V1–V25 success=1, không có migration thất bại hoặc V26–V28. Ba cột connection_id/qr_code_data/symptom_progression đều chưa tồn tại.
- JAR hiện có dùng flyway-core/sqlserver12.4.0, Spring Boot4.1.2, JDBC13.4.0.jre11. History không lưu phiên bản binary đã từng áp dụng migration; không suy ra thông tin đó.
- **25/25 checksum source khớp history**. Đã kiểm thuật toán qua bytecode `org.flywaydb.core.internal.resolver.ChecksumCalculator` của thư viện12.4.0: CRC32 UTF-8 bỏ BOM, bytes từng dòng không newline, signed32. Đây là kiểm checksum độc lập, chưa chạy Flyway validate API hoặc full schema compare.
- COUNT hiện đều0: Invoice, PaymentRequest, PaymentEvent, Payment, PaymentAllocation, RefundRequest, Refund, BookingHold, OnlineSlot, SlotReservation, VideoSession, VideoParticipation, PrevisitResponse. Vì các bảng tài chính trống nên tại DB thử không có pending/DEMO/thực thu chưa phân bổ/hoàn đang chờ trong các bảng vừa kiểm. Không suy DB chính cũng trống.
- Không có FK/CHECK disabled hoặc untrusted, user view, DML trigger, synonym hoặc dependency có referenced_database_name trong catalog thử. Chưa chứng minh SQL động/code ngoài DB không truy cập chéo, chưa kiểm toàn schema drift, quyền/dung lượng backup hoặc restore thực tế. Không kiểm DB chính; mốc main trong R00/SC01 là bằng chứng lịch sử.

### Phương án được chọn

Giữ nguyên chuỗi, backup và diễn tập restore độc lập rồi áp dụng **V26 → V27 → V28**, Flyway target28, validate-on-migrate. Không skip V26, sửa checksum/history, baseline mới, repair hoặc reset. Đây là schema tương thích trung gian mở khóa QR, chưa là schema onsite cuối. Ba migration không tạo bảng, dự kiến vẫn63 bảng; vẫn cần khóa DDL và kiểm dữ liệu trước/sau.

| Migration | SQL/checksum source | Quyết định |
|---|---|---|
| V26 | ADD VideoParticipation.connection_id UNIQUEIDENTIFIER NULL; UX_VideoParticipation_connection unique(session_id,account_id,connection_id), filter connection_id IS NOT NULL; CRC1466996400 | Chỉ video, tạm đi qua để bảo toàn lịch sử; drop bảng/index bằng migration contract sau khi hết caller và đủ retention |
| V27 | ADD PaymentRequest.qr_code_data NVARCHAR(4000) NULL; CRC-588688074 | KEEP cho checkout QR; sys.columns.max_length8000byte. Không backfill QR giả hoặc coi QR là đã thu |
| V28 | ADD PrevisitResponse.symptom_progression NVARCHAR(2000) NULL; CRC1811113608 | Caller hiện là OnlinePrevisitRepository/Service/DTO. Tạm áp dụng rồi xem xét bỏ riêng cột sau khi hết caller và bảo toàn dữ liệu; max_length4000byte. Giữ bảng và symptoms/current_medications/other_notes trực tiếp |

Không chọn baseline mới vì history hợp lệ, code/test còn JOIN online/refund; baseline không giải quyết caller và gây thêm đường nâng cấp. Có thể kiểm replay V1–V28 trên DB rỗng độc lập bằng dữ liệu giả ở bước sau, không reset DB thử hiện tại hoặc copy bệnh nhân thật; replay không thay diễn tập nâng cấp V25.

### SQL cần giữ

- V1 Patient/Staff.avatar_url/avatar_public_id cho Cloudinary; V4 FileObject, SystemSetting, AuditEvent/CommandReceipt; không cần migration Cloudinary mới ở V26–V28.
- V5–V8/V17–V24: Appointment/Encounter, PrevisitResponse, tiền sử/snapshot, clinical/results/review, danh mục/đơn thuốc. Giữ WorkAssignment ONSITE **và LAB**, clinical fully_paid_at/expires_at/validity_days; không đổi hạn legacy.
- V9/V11: Invoice/InvoiceLine, PaymentRequest/Event/Payment/Allocation và FK/index chống trùng. Giữ UQ_PaymentRequest_merchant_request_key, UX_PaymentRequest_provider_order_ref, UQ_PaymentEvent_provider_event_key, UQ_Payment_idempotency_key, UX_Payment_provider_transaction, UQ_PaymentAllocation_payment_id_invoice_line_id, IX_PaymentAllocation_line, IX_Payment_invoice_paid.
- Schema V9 đủ giữ thực thu Payment.amount, chứng cứ PaymentEvent.redacted_payload, phần dư = amount - SUM(Allocation.amount); không thêm bảng ngoại lệ/hoàn. Payment.invoice_id NOT NULL: callback không xác định được invoice giữ Event REVIEW với payment_request_id NULL, không tạo Payment/invoice giả. Giữ định danh provider và thời điểm thực có, không sửa phân bổ để che tiền thừa.
- V25 FileObject.binary_data/CK_FileObject_storage cho ảnh CLS; giữ url/cloudinary_public_id nullable, UX_FileObject_cloudinary_public_id filtered và nhánh Cloudinary legacy. Không xóa FileObject theo việc bỏ Refund.evidence_file_id.
- F02: expiry chỉ đổi trạng thái thực hiện CLS; giữ dòng đã trả, amount, Allocation/Payment, không tính lại chứng từ theo giá mới hoặc tạo RefundRequest.

### Contract sau này: đối tượng và phụ thuộc sơ bộ

Đây chưa là DDL. V29 hiện là số trống kế tiếp, phải kiểm lại lúc viết migration. Chỉ contract sau khi caller sạch và dữ liệu lịch sử được bảo toàn.

| Thành phần | Phụ thuộc đã thấy và hướng xử lý |
|---|---|
| VideoParticipation → VideoSession | FK_VideoParticipation_session_id/account_id, FK_VideoSession_encounter_id; drop con trước cha sau retention, index V26 đi cùng bảng |
| Appointment.online_slot_id/hold_id | FK_Appointment_online_slot_id/hold_id, UX_Appointment_online_slot_active/hold_id, CK_Appointment_visit_source. Bỏ JOIN/caller, xử lý lịch sử rồi thay CHECK/drop index/FK/cột; không gán lịch sử online thành onsite |
| Invoice.hold_id | FK_Invoice_hold_id, UX_Invoice_hold_id, CK_Invoice_source_xor. Đích encounter_id bắt buộc; không đổi NOT NULL nếu còn invoice hold cần giữ, không tạo encounter giả hoặc xóa hóa đơn đã thu |
| SlotReservation → BookingHold → OnlineSlot | FK_SlotReservation_slot_id/hold_id; BookingHold FK patient_id/slot_id/requested_doctor_id/price_id; OnlineSlot FK assignment_id. Sau gỡ inbound Appointment/Invoice, drop theo thứ tự trên cùng PK/UQ/index nội bộ, gồm IX_BookingHold_status_expires. Giữ bảng cha nghiệp vụ trực tiếp |
| Refund → RefundRequest | FK_Refund_request_id/processed_by/evidence_file_id; FK_RefundRequest_payment_id/allocation_id/requested_by; IX_Refund_request_refunded/IX_RefundRequest_status_date, PK/UQ/idempotency thuộc bảng. Bỏ mọi producer/consumer/JOIN trước; chỉ drop sau gate lịch sử thực chi |
| Room/WorkAssignment/ServicePrice | Thu hẹp CK_Room_type, CK_WorkAssignment_mode, CK_ServicePrice_visit_mode để bỏ ONLINE, giữ LAB/phòng vật lý/giá hiệu lực. Không bỏ mode máy móc; IX_WorkAssignment_day_mode_specialty_shift và IX_Appointment_doctor_mode_status còn phục vụ truy vấn. Có thể bỏ discriminator dư khi hết caller hoặc giữ với CHECK onsite nếu còn dùng hợp lý |
| InvoiceLine.cancel_reason và Appointment/event | CK_InvoiceLine_cancel_reason có BOOKING_EXPIRED/APPOINTMENT_CANCELLED; chỉ thu hẹp enum khi hết dữ liệu/caller tương ứng. Không coi mọi trạng thái CANCELLED là online, không thay dòng CLS đã trả khi expiry. Kiểm CHECK/default/index theo cột trước DROP |
| SystemSetting/quyền/PrevisitResponse | Bỏ ONLINE_HOLD_SECONDS, sửa CK_SystemSetting_known_key, giữ CLS_VALIDITY_DAYS; gỡ liên kết quyền online/refund theo FK trước xóa quyền, giữ CASHIER. V28 chỉ bỏ cột riêng khi hết caller/đủ retention, giữ triệu chứng trực tiếp |

Đích đơn giản là bỏ hẳn7 bảng chuyên biệt cùng cột/FK/index/CHECK/settings dư sau các gate, không giữ runtime dư vĩnh viễn và không thêm workflow hoàn/ngoại lệ. **DB thử trống chưa đủ cho DROP** vì caller ngoài R03.a còn tồn tại. Chưa ấn định số bảng cuối khi chưa xác minh lịch sử ở môi trường sẽ nâng cấp.

Nếu có hồ sơ online/giao dịch thực/hoàn đã chi: ngừng tạo mới, giữ liên kết chứng từ và phép tính net thực thu-thực chi; lưu lịch sử bất biến có đối chiếu số lượng/tổng tiền/định danh/FK và khả năng truy xuất trước contract. Không chỉ backup rồi xóa khả năng tra cứu. Nơi lưu/truy xuất lịch sử cần chốt theo dữ liệu thực, không tự xây workflow. Request EXPIRED/DEMO/pending vẫn có thể nhận IPN muộn; giữ định danh/chứng cứ xác minh trong thời gian cần thiết. Không xóa Payment/Event/Allocation theo trạng thái Request, không coi dư là tiền đã phân bổ hoặc refund.

### Runbook dự kiến — chưa chạy

1. Kiểm process/port/config và dừng đúng writer thử có Flyway/jobs; không tác động phiên chính. Ghi HEAD/dirty diff, thư viện, history/CRC/schema, thống kê dữ liệu trước apply. Kiểm **cả datasource URL và Flyway URL** đúng DB thử/instance. Nếu bằng chứng lệch V25/CRC/precondition thì dừng đánh giá lại; không dùng migrationmain.
2. Kiểm quyền BACKUP/RESTORE, SQL service account, dung lượng và đường dẫn phía server. Instance báo thư mục backup mặc định dưới đây; tên file phải mới và duy nhất, không INIT/FORMAT đè bản cũ. SQL dự kiến chạy từ master:

```sql
IF DB_ID(N'SuncareClinicMigrationTest') IS NULL THROW 51000, 'Trial database missing', 1;
BACKUP DATABASE [SuncareClinicMigrationTest]
TO DISK=N'C:\Program Files\Microsoft SQL Server\MSSQL16.SQLEXPRESS\MSSQL\Backup\SuncareClinicMigrationTest_R07_preV28_NEW.bak'
WITH COPY_ONLY, CHECKSUM;
RESTORE VERIFYONLY FROM DISK=N'C:\Program Files\Microsoft SQL Server\MSSQL16.SQLEXPRESS\MSSQL\Backup\SuncareClinicMigrationTest_R07_preV28_NEW.bak' WITH CHECKSUM;
```

3. VERIFYONLY không thay restore diễn tập. Dùng RESTORE FILELISTONLY rồi restore ra tên rehearsal riêng, MOVE từng logical file sang file vật lý mới; không WITH REPLACE/đè file hoặc DB hiện có. Kiểm DB_NAME, paths, history/data/tổng tiền sau restore. Chưa thực hiện backup/restore ở R07.a.
4. Java21 + native-auth DLL đúng phiên bản/architecture. Từ backend/, lệnh dự kiến dưới đây dùng đúng startup migration hiện có của repo. Diễn tập trước với DB rehearsal bằng cách đổi **cả hai URL**; sau khi đạt mới chạy DB thử. Không coi lệnh dự kiến là đã nghiệm thu startup V28:

```powershell
$trialJdbc = 'jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true'
$migrationArgs = "--spring.datasource.url=$trialJdbc --spring.flyway.url=$trialJdbc --spring.flyway.enabled=true --spring.flyway.target=28 --spring.flyway.validate-on-migrate=true --spring.flyway.baseline-on-migrate=false --spring.flyway.clean-disabled=true --spring.sql.init.mode=never --spring.main.web-application-type=none --spring.devtools.restart.enabled=false --suncare.bootstrap.admin.enabled=false --suncare.clinical.carryover-enabled=false --suncare.clinical.expiry-enabled=false"
.\mvnw.cmd '-Dspring-boot.run.profiles=migrationtest' "-Dspring-boot.run.arguments=$migrationArgs" spring-boot:run
```

Không thêm Maven Flyway plugin chỉ để chạy kế hoạch. Profile migrationtest bật Flyway sẵn: không dùng mặc định đó khi chạy test. Phân biệt migration log với lỗi context sau migrate; không repair/replay DDL vì app exit lỗi. Dừng đúng tiến trình migration nếu còn sống; API/test sau đó phải explicit Flyway=false, SQL init never, bootstrap/carryover/expiry=false.

5. Hậu kiểm: history1–28 success, CRC1–25 không đổi, CRC26–28 đúng bảng; kiểu/nullable/max_length của3 cột và unique/filter index26 đúng;63 bảng, FK/CHECK trusted/enabled. So schema metadata và dữ liệu/tổng tiền/snapshot trước-sau, không orphan/allocation vượt Payment hoặc dòng; unique chống trùng còn nguyên, không đổi hạn CLS/sinh refund. Không chỉ kiểm số bảng.
6. Nếu lỗi: dừng writer, kiểm history/catalog trước. DDL SQL Server hỗ trợ transaction nhưng phải xác minh rollback từng migration; cả chuỗi không atomic, V26 có thể đã commit trước V27 lỗi. Không sửa history/checksum hoặc repair che lỗi. Giữ DB lỗi điều tra, restore backup đã kiểm sang **DB thử độc lập** bằng MOVE, kiểm version/data/tiền rồi trỏ có chủ đích cả hai URL sang bản phục hồi. Restore cùng tên DB thử là hành động riêng sau xác minh mục tiêu; không reset/xóa DB trong lượt này, tuyệt đối không restore đè main. Chỉ retry khi nguyên nhân và preconditions hợp lệ.

### Kiểm thử mở khóa sau đồng bộ

- SQL checkout: tạo PaymentRequest onsite, persist/read QR/reference, giới hạn4000 ký tự, retry, quyền/owner/invoice-state, cạnh tranh CASH trong lúc provider call; không giữ transaction khi gọi provider. Mock provider chỉ chứng minh adapter/SQL.
- IPN sai chữ ký/lặp, query, partial/full/over/late, DRAFT/VOID/closed, rollback,2 kết nối SQL thật cho CASH–MoMo/duplicate. Giữ Payment actual amount, cap Allocation theo debt, dư không cản complete, không booking/refund; CLS đủ tiền READY/hạn10 ngày, expiry giữ chứng từ.
- Chạy lại default/package và IT liên quan với Flyway/jobs tắt và DB thử explicit. Ba QR SQL case lịch sử đang Disabled phải rà fixture/oracle onsite ở R03.b trước bật, không nghiệm thu kỳ vọng online/demo/hoàn. Không dùng SqlServerConnectivityIT hardcode SuncareClinic/61bảng trong code hiện tại (hướng dẫn58bảng cũ đã lỗi thời) cho DB thử63bảng hoặc sửa assertion che lệch schema.
- QR bản in, quyền bác sĩ/thu ngân/client demo còn R03.b. Sandbox cần credential/provider/IPN/query thật; V28 không tự cung cấp môi trường hoặc hoàn thiện UI. Không báo QR thanh toán thật đạt từ mock/event giả.
- Gate thực thi: backup+restore rehearsal đạt, migrate26–28 đạt, history/schema/data hậu kiểm đạt và tests liên quan đạt. Hiện **chưa chạy** các gate này; R07.a chỉ hoàn thành phương án.

## R03.a — hiện trạng thanh toán sau tách, 2026-12-04

Không thêm/sửa/chạy DDL. Backend MoMo đã bỏ các producer RefundRequest và xác nhận booking; dùng `PaymentEvent.redacted_payload` có sẵn từ V9 để lưu allowlist amount thực nhận/providerResponseTime/source/orderId/requestKey/matchesRequest. Payment giữ toàn bộ số đã xác minh khi xác định được invoice; phần không phân bổ là chênh lệch với Allocation. Unknown order giữ Event REVIEW/request NULL, không tạo invoice giả vì Payment.invoice_id bắt buộc. Dữ liệu lịch sử và phép tính Refund thực chi giữ nguyên. Đây là hiện trạng R03.a, các đánh giá R01 bên dưới là snapshot trước sửa.

`Payment.paid_at` hiện vẫn là thời điểm nhận xác minh (`PaymentEvent.received_at`), không phải chứng cứ giờ provider thu. `responseTime` trong tài liệu query MoMo chỉ là giờ trả kết quả; lưu riêng vào JSON, không dùng nó để tự sửa lịch sử/deadline. Event legacy không có JSON giữ nguồn amount request mà pipeline cũ đã so khớp trước khi lưu. Việc giữ lịch sử đã thu/chi và request DEMO cũ cần kiểm trước contract schema R07, không xóa hàng loạt.

DB thử được R03.a kiểm tại V25, thiếu PaymentRequest.qr_code_data; settlement/IPN/query không đọc cột đó nên thử được. Checkout chuẩn bị/tạo/lưu QR thực vẫn cần V27 và bị chặn; mock QR không thay SQL acceptance. Kết quả và lệnh thực tế ở mục R03.a PROGRESS.md. Chuẩn bị đường forward/checksum/retention thuộc R07.a trước nghiệm thu QR R03.b; không sửa migration áp dụng hoặc bật Flyway khi chạy test.

## R01.policy — khả năng đáp ứng schema/kiến trúc (đọc source, chưa thử runtime)

**Đánh giá:** phương án phù hợp và đơn giản hơn workflow hoàn. Schema thanh toán hiện có đủ biểu diễn giao dịch thuộc invoice/request đã xác minh, kể cả tiền muộn, thừa hoặc không phân bổ; chưa cần thêm bảng, cột hay trạng thái chỉ để thực hiện F03/F04. Đây không phải kết luận code đã đáp ứng hoặc DB thực tế đã tương thích QR.

| Bằng chứng thực tế | Khả năng giữ / phần cần thay đổi sau R01 |
|---|---|
| V9 Payment: invoice_id NOT NULL, payment_request_id nullable, amount DECIMAL(19,0), status CONFIRMED; không bắt buộc tồn tại Allocation | Lưu toàn bộ thực thu đúng invoice và Payment không Allocation được; không tạo invoice giả cho giao dịch chưa khớp nguồn |
| V9 UQ PaymentEvent.provider_event_key; UX_Payment_provider_transaction(method, provider_transaction_ref); UQ Payment.idempotency_key; UQ Allocation(payment_id,invoice_line_id) | Giữ chống lặp event và provider transaction. Unique không tự chặn tổng phân bổ vượt Payment hoặc số phải thu; cần transaction/khóa và kiểm lại số dư |
| V9 PaymentEvent có reference, verification/processing status, payload_hash, redacted_payload nullable | Giữ chứng cứ kỹ thuật đã lược bí mật; không cần raw secret. Request/Event/Payment/Allocation phải truy vết được một giao dịch, không chỉ giữ hash thay Payment |
| MomoVerifiedEventService.process ghi event trong transaction riêng rồi settlement.apply | Tái sử dụng receipt/retry sẵn có; event tồn tại khi settlement lỗi, cần kiểm replay sau lỗi/khởi động lại. Không thêm event bus hoặc module ngoại lệ |
| MomoSettlementService.alreadyRecorded + lockCommand và unique SQL; allocate dùng remaining.min(outstanding), Invoice ISSUED, CashPaymentService.payableOrders | Tái sử dụng chống trùng và giới hạn phân bổ; không dựa mỗi unique event vì IPN/query có key khác nhau. EXPIRED request không phải lý do từ chối tiền muộn nếu invoice còn đủ điều kiện |
| MomoSettlementService.apply/applyOnline và MomoSettlementRepository.requestOverpaymentRefund/requestLatePaymentRefund | Chưa đúng đích: phải gỡ booking online và mọi producer RefundRequest; vẫn insert Payment đủ số tiền, phân bổ hợp lệ rồi giữ phần dư bằng chênh lệch, không tạo hàng đợi nghiệp vụ |
| MomoIpnService.receive kiểm chữ ký/amount/request trước events.process; MomoSettlementRepository.event lấy amount từ Request | Đúng với giao dịch khớp request; lệch amount/không khớp nguồn hiện bị từ chối trước lưu event. Không báo đã lưu đầy đủ mọi giao dịch chỉ từ code hiện tại; R03 cần giữ dấu vết an toàn và xác minh/query trước ghi thực thu; chỉ bỏ refund là chưa đủ |
| MomoSettlementRepository.insertPayment dùng PaymentEvent.received_at làm paid_at; MomoReconciliationService.reconcile(invoiceId) chọn request mới nhất | Hiện paid_at là mốc nhận xác minh, chưa phải bằng chứng thời điểm provider thu. Không suy mốc lịch sử từ đó; đối soát request cũ phải dùng đúng định danh, không chỉ latest. R03 kiểm khả năng provider trả metadata và lưu bằng dữ liệu sẵn có khi cần, chưa kết luận phải migration |
| EncounterRepository.clinicalResultsReviewed bỏ qua CANCELLED; billingSettled so từng dòng ACTIVE với allocation trừ Refund lịch sử, còn join hold_id | Phù hợp hướng F02/F04: dòng đã trả giữ nguyên, Order hủy không cần review, không xét phần dư Payment. R02 bỏ hold source, giữ FINAL/DRAFT/review/quyền; không bỏ Refund join lịch sử trước bảo toàn phép tính thực chi |

Giới hạn: không chạy SQL, provider Sandbox, concurrency hoặc migration ở R01.policy. R00 ghi DB V25 trong khi QR main dùng V27: vẫn là gate môi trường trước IT, không phải lý do thêm module. Dữ liệu lịch sử thực chi phải đối chiếu trước loại schema refund ở R07; phần dư dữ liệu mới không đồng nghĩa được xóa nghĩa vụ cũ.

## Thiết kế đích R01 — 2026-12-04 (chưa có DDL)

Các phần V1–V25 bên dưới là thiết kế/handoff lịch sử, không chứng minh schema vừa được kiểm tra. Baseline R00 đọc hai DB trên cổng 1433: V25, 63 bảng nghiệp vụ; source có V26–V28. Code QR dùng PaymentRequest.qr_code_data từ V27 nên chưa tương thích đủ với DB V25; không chạy Flyway trong R01.

- KEEP: Account/organization, lịch ONSITE/LAB, Appointment/Encounter, PrevisitResponse (triệu chứng trực tiếp), clinical/results/ảnh SQL, prescription, Invoice/Line, PaymentRequest/Event/Payment/Allocation, audit/receipt/settings và avatar Cloudinary.
- REMOVE khỏi schema vận hành đích: OnlineSlot, SlotReservation, BookingHold, VideoSession, VideoParticipation, RefundRequest, Refund; FK/index/check/view/trigger/cột hold/slot/mode online và quyền/settings liên quan phải lần theo trước DDL. Không chỉ DROP bảng theo danh sách này.
- MODIFY: nguồn Invoice chỉ Encounter; lịch/giá/phòng không ONLINE, booking không chờ thanh toán; PaymentRequest chỉ hóa đơn trực tiếp/CLS, giữ metadata QR/provider chống trùng. Không tự xóa PrevisitResponse hoặc enum/status lịch sử khi dữ liệu còn tham chiếu.
- REFUND lịch sử: không còn workflow hoặc API mới; phải kiểm thực thu/thực chi/đang chờ, FK và phép tính net trước bỏ bảng runtime. Chốt lưu giữ có kiểm soát hoặc cấu trúc lịch sử bất biến trước DROP; không tự hoàn tất nghĩa vụ, không mất chứng từ. Chưa xác định số bảng đích cố định khi chưa chốt cách giữ dữ liệu lịch sử.
- CLS: bác sĩ phụ trách chỉ hủy chưa thu/chưa bắt đầu, trước tiếp nhận; sau thu chỉ SYSTEM hết hạn 10 ngày từ fully_paid_at khi chưa bắt đầu. Không tạo refund; InvoiceLine đã trả khi expiry giữ nguyên và hiển thị CLS hết hạn/hủy (F02 đã chốt), MoMo ngoại lệ theo F03 đã chốt tại docs01.

Giữ nguyên toàn bộ migration V1–V28 trong repository; chỉ migration tiến ở phiên bản trống kế tiếp sau kiểm tra lại. R07.a thiết kế/chuẩn bị schema thử trước MoMo IT, R07.b contract sau khi mọi caller đã chuyển; không reset/baseline lại DB. Preflight đọc history/checksum, pending request/event, tiền muộn, allocations/refunds, online/history/symptoms; backup và diễn tập DB thử trước apply riêng được giao. R01 không sửa SQL hoặc chạy migration.
# SUNCARE CLINIC — SQL SCHEMA PLAN

### Bổ sung V24 — kiểu nhập chỉ số CLS (2026-11-28)

Thêm duy nhất ServiceAnalyte.value_type varchar(16) NOT NULL, CHECK NUMERIC/TEXT,
không default và không sửa V1–V23. Không tạo bảng mới hoặc thay đổi ResultVersion/ResultValue.
Seed danh mục theo P27.a bằng script riêng:72 dòng/23 LAB,55 hoạt động/17 chờ xác nhận,
toàn bộ reference_text NULL theo quyết định chủ dự án. Cách áp dụng và manifest:
[SERVICE_ANALYTES.md](SERVICE_ANALYTES.md). Kết quả thực tế chỉ ghi ở PROGRESS.md.

### Bổ sung V21 — dữ liệu Drug, không đổi schema (2026-11-27)

V21__seed_outpatient_drug_catalog.sql thêm400 công thức generic từ FDA NDC/openFDA vào Drug V8; không bảng/cột/index mới. Giữ bản ghi hiện có bằng kiểm mã và khóa ingredient/strength/dosage_form/unit; trùng mã khác công thức thì dừng, không ghi đè. Đã kiểm trên SuncareClinicMigrationTest; main chưa chạy. Nguồn/provenance và cách cập nhật main: [DRUG_CATALOG.md](DRUG_CATALOG.md). Kết quả và trạng thái thực tế chỉ ghi ở PROGRESS.md.

## 1. Thông tin chung

- Database: SuncareClinic
- DBMS: Microsoft SQL Server 2025
- Server: DESKTOP-4FOOJD8
- Backend: Spring Boot, Java 21, Maven
- Ngày lập: 2026-11-01
- Trạng thái: Thiết kế, chưa triển khai SQL

## 2. Tài liệu nguồn

1. 01-nghiep-vu.md
2. 03-tu-dien-du-lieu.md
3. 04-trang-thai-phan-quyen.md
4. docs/PROJECT_STATE.md

Tài liệu 03 là nguồn xác định bảng, cột,
kiểu dữ liệu và các quan hệ.

Không tự ý thêm bảng hoặc cột nghiệp vụ
ngoài thiết kế đã được chốt.

## 3. Danh sách bảng

### A. Tài khoản và tổ chức (14)

- Account
- Patient
- Staff
- Role
- Permission
- AccountRole
- RolePermission
- Department
- Specialty
- DepartmentSpecialty
- StaffDepartment
- StaffSpecialty
- DepartmentHeadAssignment
- Room

### B. Danh mục và lịch làm việc (11)

- Service
- RoomService
- ServicePrice
- ShiftDefinition
- WorkSchedule
- WorkAssignment
- OnlineSlot
- SlotReservation
- BookingHold
- Appointment
- AppointmentEvent

### C. Khám và hồ sơ (9)

- Encounter
- PatientHistory
- PatientAllergy
- EncounterHistorySnapshot
- VitalSign
- PrevisitResponse
- Diagnosis
- ClinicalReview
- EncounterEvent

### D. Chỉ định và kết quả CLS (7)

- ClinicalOrder
- ClinicalQueueEntry
- ClinicalOrderEvent
- ResultVersion
- ServiceAnalyte
- ResultValue
- ResultAttachment

### E. Đơn thuốc (3)

- Drug
- Prescription
- PrescriptionItem

### F. Hóa đơn và thanh toán (8)

- Invoice
- InvoiceLine
- PaymentRequest
- PaymentEvent
- Payment
- PaymentAllocation
- RefundRequest
- Refund

### G. Vận hành (6)

- VideoSession
- VideoParticipation
- FileObject
- SystemSetting
- CommandReceipt
- AuditEvent

Tổng cộng thiết kế V1–V11: 58 bảng nghiệp vụ. V13 thêm AuthToken; V17 thêm Allergen và liên kết PatientAllergy → Allergen: hiện 60 bảng nghiệp vụ (không tính flyway_schema_history và sysdiagrams của SSMS). Allergen có mã/tên duy nhất, ngừng áp dụng thay xóa; PatientAllergy giữ tên lúc ghi nhận, hỗ trợ nhiều chất và ghi chú bắt buộc khi chưa có trong danh mục. Migration không tự đối chiếu tên tự do cũ hoặc sửa snapshot Encounter đã chốt.

Không tạo bảng EMR riêng để sao chép
dữ liệu Encounter.

Không tạo bảng Discount, CreditNote,
quản lý kho thuốc hoặc BHYT.

## 4. Quy ước SQL

### Khóa chính

- bigint IDENTITY cho các bảng thông thường.
- Bảng nối sử dụng khóa ghép khi tài liệu
  quy định rõ.
- ID không thay đổi hoặc tái sử dụng.

### Khóa ngoại

- FK sử dụng bigint khi tham chiếu ID.
- Tuân thủ quan hệ trong từ điển dữ liệu.
- Không sao chép mã định danh vào snapshot.
- Account tham chiếu Patient hoặc Staff,
  không lưu Account ID ngược trong hồ sơ.

### Kiểu dữ liệu

- Tiền VND: decimal(19,0)
- Số lượng: decimal(12,3)
- Số đo: decimal(18,6)
- Ngày: date
- Ngày giờ UTC: datetime2(3)
- Văn bản Unicode: nvarchar
- Status: varchar(32)
- Mã nghiệp vụ: varchar(40)
- Chống lost update: rowversion

### Ràng buộc

- PRIMARY KEY
- FOREIGN KEY
- UNIQUE
- Filtered UNIQUE INDEX khi được yêu cầu
- CHECK theo miền giá trị nghiệp vụ
- NOT NULL theo từ điển
- DEFAULT cho các trường thích hợp

Không dùng float để lưu tiền.

Không dùng ordinal enum để lưu trạng thái.

Không tự thêm ON DELETE CASCADE.
Chỉ sử dụng khi đã xác minh an toàn nghiệp vụ.

## 5. Các ràng buộc đặc biệt

### Account

Mỗi Account thuộc đúng một hồ sơ
Patient hoặc Staff.

Account.patient_id và Account.staff_id
phải thỏa mãn XOR theo account_type.

### Organization

Một nhân viên chỉ có một khoa chính
tại cùng thời điểm.

Các khoảng phân công không được giao nhau
nếu nghiệp vụ không cho phép.

### Scheduling

Không cho phép trùng phân công
bác sĩ hoặc phòng.

OnlineSlot có thời lượng 20 phút.

SlotReservation bảo vệ quyền chiếm slot.

BookingHold có thời hạn 5 phút.

Không đặt UNIQUE vô điều kiện trên
Appointment.online_slot_id.

### Clinical

Một Encounter thuộc một Appointment.

ClinicalOrder thuộc một Encounter
và một dịch vụ.

ResultVersion bảo toàn các bản đã phát hành.

ResultAttachment nối FileObject
với ResultVersion.

### Billing

Tiền sử dụng decimal(19,0).

InvoiceLine giữ nguyên số tiền gốc
sau khi hủy.

PaymentAllocation bảo toàn phân bổ tiền.

RefundRequest và Refund lưu riêng.

Không tạo bảng giảm giá.

Không ghi nhận thanh toán giả khi
giao dịch thất bại.

### Audit

AuditEvent lưu thông tin kiểm toán
không chứa mật khẩu hoặc token.

Các event lịch sử phải được bảo toàn.

## 6. Nguyên tắc thiết kế Migration

- Sử dụng SQL migration có quản lý phiên bản.
- Chỉ áp dụng lên database SuncareClinic.
- Migration phải có thứ tự phụ thuộc rõ ràng.
- Bảng được tham chiếu phải tồn tại trước
  khi tạo FOREIGN KEY tương ứng.
- Không chạy migration chưa được kiểm tra.
- Không tự động xóa bảng hoặc dữ liệu.
- Không sử dụng Hibernate tự tạo schema
  thay cho migration đã kiểm soát.
- Kiểm tra migration trên database rỗng.
- Lưu bằng chứng sau khi áp dụng thành công.

Thứ tự triển khai logic:

1. Hồ sơ, tài khoản và danh mục nền tảng.
2. Quan hệ tổ chức, dịch vụ và lịch làm việc.
3. BookingHold, Appointment và Encounter.
4. ClinicalOrder, kết quả và đơn thuốc.
5. Invoice, Payment và Refund.
6. Các thành phần vận hành, audit và ràng buộc
   còn phụ thuộc.

FileObject phải được tạo trước các bảng
cần tham chiếu đến nó.

Đây là thứ tự logic, chưa phải thứ tự
CREATE TABLE cuối cùng.

## 7. Những việc cần xác minh trước khi viết SQL

- Phiên bản Spring Boot chính xác.
- Công cụ migration và dependencies tương thích.
- Schema vật lý và cách đặt tên migration.
- Toàn bộ miền trạng thái theo tài liệu 04.
- Thứ tự tạo bảng theo FK thực tế.
- Các UNIQUE INDEX có điều kiện.
- Những ràng buộc cần transaction ở Backend.
- Chiến lược khởi tạo tài khoản quản trị.

Không tự suy đoán dữ liệu cấu hình
ca làm việc, giá dịch vụ hoặc tài khoản.

## 8. Trạng thái thực hiện

- [x] Đọc tài liệu nghiệp vụ.
- [x] Đọc từ điển dữ liệu.
- [x] Kiểm tra cấu trúc Backend.
- [x] Xác nhận API đã có.
- [x] Lập danh mục 58 bảng.
- [ ] Xác minh dependencies migration.
- [ ] Viết SQL migration.
- [ ] Kiểm tra cú pháp SQL.
- [ ] Áp dụng migration.
- [ ] Kiểm tra PK, FK, UNIQUE, CHECK.
- [ ] Kiểm tra dữ liệu và transaction.
- [ ] Cập nhật PROJECT_STATE.md.

Không đánh dấu các hạng mục chưa kiểm thử
là hoàn thành.

## Bổ sung V18 — DiagnosisConcept (2026-11-25)

Nguồn dữ liệu: phụ lục `06-byt-kem.pdf` tại `https://datafiles.chinhphu.vn/cpp/files/vbpq/2026/4/06-byt-kem.pdf`, 1.271 trang, SHA256 `8639f5eeb77b571363dc841923095895d2498748f9bc6620f50710a6da9159e2`. JSON giữ 15.844 dòng, trong đó 12.878 dòng được phép chọn theo các cột nguồn đã trích. Đây không phải bằng chứng đối chiếu thủ công toàn bộ mã/quy tắc ICD.

Ngoại lệ nguồn: dòng 15.750, trang 1.258 in mã `U13/9` nhưng tên chứa `U13.9`. Giữ nguyên mã in trong nguồn, lưu `sourceIssue` trong JSON và khóa cả `selectable`/`primaryAllowed`; không tự sửa hoặc tự ánh xạ mã này. Mã không đủ chi tiết/chỉ dùng thống kê tử vong và cờ không được làm bệnh chính được lấy từ các cột tương ứng của phụ lục, không suy từ tên bệnh.

Tái tạo từ thư mục `backend/`: chạy `python scripts/prepare_icd_catalog.py` (cần `pypdf`), đọc lại toàn bộ PDF; script không đọc cache `target/icd-source/rows.json`. So sánh JSON mới với bản đã rà trước khi import, đặc biệt A99, X60 và ngoại lệ U13/9. Thử `powershell -File scripts/Import-DiagnosisCatalog.ps1 -Database SuncareClinicMigrationTest -Rollback` trước khi nhập thật. Import chạy transaction SERIALIZABLE, từ chối xung đột thay vì ghi đè, không tự bật mã inactive; mỗi dòng mới có audit SYSTEM kèm URL/hash nguồn. Không sửa V18 đã áp dụng.

Thêm 1 bảng DiagnosisConcept sau V17 Allergen, tổng dự kiến 61 bảng nghiệp vụ (58 nền + AuthToken + Allergen + DiagnosisConcept; không tính flyway_schema_history/sysdiagrams). Thêm FK nullable và snapshot phiên bản/tên trên Diagnosis; không tự ánh xạ legacy. Dữ liệu ICD chính thức nằm ở scripts/data/icd10-vn-2026.json, import riêng có audit bằng Import-DiagnosisCatalog.ps1; không nhúng dữ liệu vào migration. Kiểm chứng hiện hành ghi tại PROGRESS.md; danh sách 58 bảng ở phần nền phía trên là mốc ban đầu.

## Bổ sung V19 — Hỏi bệnh theo lượt khám (2026-11-26)

Theo chấp thuận của chủ dự án, bổ sung tối thiểu `Encounter.history_of_present_illness` (NVARCHAR(MAX), API tối đa 20.000 ký tự), bảng `Symptom` (id, name NVARCHAR(200), normalized_name tính toán, is_active, created_at) và `EncounterSymptom` (encounter_id, symptom_id nullable, name_snapshot, normalized_name, display_order). Tổng sau V19: 63 bảng nghiệp vụ; V1–V18 giữ nguyên.

FK triệu chứng nullable phân biệt nội dung tự nhập theo lượt khám với danh mục dùng chung. Unique tên chuẩn hóa và thứ tự trong từng Encounter; ứng dụng chống trùng không phân biệt hoa/thường/dấu tiếng Việt/khoảng trắng. Tên danh mục được chốt từ server, giữ snapshot đã ghi nhận khi danh mục đổi tên/ngừng hoạt động. Không seed triệu chứng giả, không tạo API ghi danh mục; dữ liệu danh mục cần nguồn được duyệt riêng.

`GET /api/doctor/symptoms?search=` chỉ DOCTOR, từ khóa tối đa 100 ký tự, rỗng trả [], tối đa 20 gợi ý active, tìm không phân biệt dấu và xử lý đ/d. `PUT /api/doctor/encounters/{id}/clinical/notes` hiện có nhận thêm `historyOfPresentIllness` và `symptoms: [{symptomId, name}]` (tối đa 50, tên tối đa 200). Bỏ qua/null field mới giữ dữ liệu cũ để tương thích; chuỗi rỗng/danh sách [] xóa nội dung tương ứng. Không ánh xạ sang examination_note hay PrevisitResponse.

Thay thế danh sách triệu chứng, cập nhật ghi chú và audit ENCOUNTER_NOTES_UPDATED trong cùng transaction, khóa Appointment → Encounter và kiểm tra rowversion hiện có. Giữ phân quyền bác sĩ phụ trách/trạng thái IN_PROGRESS, không đổi vòng đời Encounter/Invoice/Prescription. V19 đã kiểm chứng trên SuncareClinicMigrationTest; chưa áp dụng DB chính trong phiên này. Bằng chứng kiểm thử và giới hạn ghi tại PROGRESS.md.

## Bổ sung V20 — seed triệu chứng cơ năng ngoại trú (2026-11-26)

V20__seed_outpatient_symptom_catalog.sql bổ sung 250 tên triệu chứng/lời than phiền thường dùng, Unicode N'...', bao phủ toàn thân20, hô hấp20, tim mạch18, tiêu hóa34, thần kinh22, cơ xương khớp22, tiết niệu20, da liễu16, tai mũi họng24, mắt18, nội tiết12, sản phụ khoa24. Nhóm chỉ là comment để rà nội dung; không thêm bảng/cột phân nhóm. Đây là danh mục ứng dụng tự biên soạn theo phạm vi chủ dự án, không phải bộ mã triệu chứng chính thức hoặc công cụ chẩn đoán. Không chứa tên bệnh/chẩn đoán, giá trị xét nghiệm hay dấu hiệu khám thực thể; mục như sốt, nước tiểu đục, tiết dịch được hiểu là người bệnh khai báo, không thay kết quả khám.

Tham khảo cách phân biệt triệu chứng với khám: [MSD chuyên gia – Khó thở](https://www.msdmanuals.com/vi/professional/rối-loạn-chức-năng-hô-hấp/triệu-chứng-của-các-bệnh-lý-hô-hấp/khó-thở), [MSD chuyên gia – Đánh giá bệnh nhân có bệnh lý tiêu hóa](https://www.msdmanuals.com/vi/professional/rối-loạn-tiêu-hóa/tiếp-cận-bệnh-nhân-có-bệnh-lý-tiêu-hóa/đánh-giá-bệnh-nhân-có-bệnh-lý-tiêu-hóa). Không nhập tên bệnh từ các bảng chẩn đoán phân biệt trong tài liệu.

V19 suy ra normalized_name NVARCHAR(4000)/8.000byte do REPLACE, gây cảnh báo vượt1.700byte của nonclustered index. V20 drop/recreate computed column/index trong transaction migration, giữ nguyên biểu thức LOWER/REPLACE đ→d/collation Latin1_General_100_CI_AI nhưng CONVERT NVARCHAR(200), giới hạn400byte, không cắt tên hợp lệ vì name cũng NVARCHAR(200). Không chỉnh V19, không đổi name/id/activity/created_at hoặc snapshot EncounterSymptom. [Microsoft – giới hạn index](https://learn.microsoft.com/en-us/sql/t-sql/statements/create-index-transact-sql?view=sql-server-ver17).

CTE VALUES + INSERT WHERE NOT EXISTS (UPDLOCK,HOLDLOCK) so sánh bằng normalized_name/cùng collation để bỏ qua mục đã có, kể cả khác dấu/hoa thường; không tự kích hoạt lại mục inactive. Danh mục được rà trùng bằng chuẩn bỏ dấu/đ/hoa thường và unique index SQL. Đổi cách diễn đạt “Đau cổ” thành “Đau vùng cổ” để không trùng khóa không dấu với “Đau cơ”. Searchable multi-select/API và cơ chế Enter tự nhập giữ nguyên; triệu chứng ngoài danh mục chỉ thuộc lượt khám. Tổng bảng vẫn63.

### Chạy có chủ đích trên DB chính

V20 phải được kiểm chứng migrationtest trước. Từ backend/, dùng Java21 và JDBC native auth DLL đã cấu hình, chạy PowerShell:

```powershell
$env:JAVA_HOME='C:/Users/ADMIN/.jdks/openjdk-21.0.2'
$env:Path="$env:JAVA_HOME/bin;D:/Nam_4/Project_1/jdbc-auth/13.4.0;"+$env:Path
.\mvnw.cmd '-Dspring-boot.run.profiles=migrationmain' '-Dspring-boot.run.arguments=--server.port=8082' spring-boot:run
```

Kiểm tra profile migrationmain trỏ đúng SuncareClinic trước khi chạy;8082 để không chiếm API8080 đang mở. Flyway áp dụng mọi version còn thiếu theo thứ tự (main phiên trước ởV18 nên chạy cảV19 rồiV20), không reset/clean/baseline/repair. Đợi log migrate thành công và ứng dụng khởi động, Ctrl+C dừng phiên migration rồi khởi động API theo cấu hình thường (Flyway mặc định tắt). Không chạy đồng thời nhiều instance đang migrate. Không tự sửa version/checksum trong flyway_schema_history.

Sau đó truy vấn dbo.flyway_schema_history: V20 success=1; sys.columns normalized_name max_length=400; dbo.Symptom có các mục Ho/Sốt/Đau bụng, không nhóm normalized_name trùng. Tổng250 là kết quả DB thử ban đầu rỗng, không ép số dòng chính bằng250 nếu có dữ liệu trước đó. API doctor search ho/sot/đau/dau bung phải trả kết quả thật; giữ giới hạn20 hiện có. Kết quả thực chạy ở PROGRESS.md; lệnh trên là hướng dẫn, không phải bằng chứng đã migrate main.

Hậu kiểm phiênV20: cả test và main hiệnV20,250 triệu chứng, normalized_name400byte,0 khóa trùng, checksum V19/V20 khớp. Agent chỉ chạy Maven profile migrationtest để kiểm thử; main được tiến trình migrationmain+DevTools đã có áp dụng lúc resource mới xuất hiện. Không chạy lại lệnh migrationmain nếu đãV20; chuyển ứng dụng về profile thường sau migration để tránh tự áp dụng version mới trong lúc phát triển. Chi tiết thời điểm và bằng chứng tại PROGRESS.md.
## V23 — bổ sung đơn vị cấp phát đã chốt

V23__complete_confirmed_drug_dispensing_units.sql điền 11 dispensing_unit NULL theo quyết định chủ dự án ngày 2026-11-27, đối chiếu chính xác mã/tên/hoạt chất/hàm lượng/dạng/unit/dose_unit. Không đổi schema, không sửa V22 hoặc đơn thuốc cũ, không quy đổi. Nguồn bổ sung: scripts/data/outpatient-drug-units-confirmed.json; kết quả chạy thực tế tại PROGRESS.md.

## V22 — đơn vị liều dùng và cấp phát

Theo quyết định mới ngày2026-11-27: thuốc viên cấp phát theo viên; thuốc lỏng/bôi dùng bao gói nguồn rõ; không thêm quy đổi. Thêm dose_unit/dispensing_unit nvarchar(50) nullable vào Drug và PrescriptionItem, giữ unit cũ cho dữ liệu cũ/tương thích. Không thêm bảng, không sửa V8/V21, không update đơn đã phát hành. API mới chỉ kê thuốc active có đủ hai đơn vị và chốt hai snapshot khi lưu; đơn cũ chưa phát hành phải xác nhận lại khi lưu trước khi issue.

Nguồn và11 mục cần rà soát nằm trong scripts/data/outpatient-drug-units.json; script prepare_drug_units.py đọc manifest V21 đã chốt, không tự chọn dung tích. 400 dose_unit/389 dispensing_unit/11 NULL cần rà soát; các bản ghi source đã chỉnh khác công thức/định danh hoặc ngoài manifest không bị ghi đè. Chi tiết tại DRUG_CATALOG.md; bằng chứng migrationtest/migrationmain tại PROGRESS.md.

## V25 — ảnh CLS nhị phân trong SQL Server (2026-11-29)

Chủ dự án thay quyết định lưu ảnh CLS: không Cloudinary, dùng FileObject.binary_data VARBINARY(MAX) nullable và ResultAttachment hiện có. Tối đa5 MiB/ảnh,5 ảnh/ResultVersion, JPG/JPEG/PNG. Không thêm bảng hoặc thay ResultVersion/Order/Queue/Service/ResultValue. FileObject tăng từ15 lên16 cột.

Hai cột cloudinary_public_id/url cho phép NULL để ảnh SQL không giả metadata Cloudinary. Thay unique constraint public_id bằng unique filtered index WHERE IS NOT NULL để nhiều ảnh SQL có NULL đồng thời và vẫn giữ unique public_id cũ. CHECK phân biệt: legacy binary NULL + public_id/url khác NULL; ảnh SQL binary khác NULL + hai cột cloud NULL + IMAGE/database/MEDICAL + MIME JPEG/PNG + DATALENGTH=byte_size trong(0,5242880]. Dữ liệu Cloudinary cũ không bị đổi. Giới hạn5 ảnh là kiểm dưới khóa transaction của Backend, không chỉ ở UI.

Không sửa V1–V24. SqlClinicalImageMigrationIT áp dụng V25 có chủ đích trên migrationtest, validate/replay và đối chiếu snapshot các bảng nghiệp vụ khác trước khi áp dụng main bằng tham số suncare.images.database=SuncareClinic. Profile thường và migrationmain mặc định tắt Flyway; không để IDE chạy migrationmain trong lúc phát triển. P39 avatar Cloudinary vẫn là việc riêng; P41 phải đọc metadata/bytes có kiểm quyền và chỉ PUBLISHED, không nhúng binary trong JSON.
