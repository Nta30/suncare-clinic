# 05 — Ràng buộc, giao dịch và chỉ mục

## Bảo vệ dữ liệu tại SQL Server

| Cơ chế | Áp dụng |
|---|---|
| PK/FK | Tất cả quan hệ trong từ điển; FK chứng từ/khám không ON DELETE CASCADE. Bảng nối có thể xóa có kiểm soát khi thu hồi quyền. |
| CHECK | Account XOR Patient/Staff theo type; Invoice XOR Encounter/Hold; Appointment XOR onsite/online; thời gian end>start; amount>0, quantity>0; numeric/text của ResultValue XOR; status nằm trong miền; mốc nullable nhất quán. |
| UNIQUE | Code; login_name chuẩn hóa; idempotency key; provider transaction; Encounter.appointment_id; InvoiceLine.order_id filtered; số phiên bản kết quả; line_no theo chứng từ. |
| Filtered UNIQUE | Account.patient_id/staff_id khác NULL; Invoice.hold_id khác NULL; một Appointment không CANCELLED/slot; một queue đang WAITING/ACCEPTED/STARTED/order; một result DRAFT hoặc CONFIRMED/order; một FINAL primary diagnosis/Encounter; một ISSUED prescription/Encounter. Các bộ trạng thái nhiều giá trị có thể cần cột active nullable được transaction duy trì nếu filter DDL không hỗ trợ biểu thức mong muốn. |
| Backend + transaction | Role/type khớp; phạm vi khoa; chống giao khoảng lịch/giá/phân công; sức chứa; đúng Patient/Encounter; tổng tiền; một phí khám/Encounter; một kết quả successor; chuyển trạng thái; điều kiện hoàn tất. |
| Bất biến | Không UPDATE/DELETE Payment, Allocation, Refund, Event; Invoice/line đã phát hành giữ nguyên nội dung và số tiền; chỉ cho chuyển dòng ACTIVE sang CANCELLED kèm metadata hủy và audit. Result/đơn đã phát hành chỉ đọc. Tài khoản ứng dụng không có quyền sửa ngoài lối ghi được kiểm soát. |

Không dùng CHECK để kiểm tra bảng khác hoặc ngày hiện tại; không dùng UNIQUE đơn thuần để chống giao khoảng. Chặn hard delete lịch sử, dùng is_active cho danh mục. FK nullable dùng filtered UNIQUE để tránh giới hạn NULL của UNIQUE SQL Server.

## Thứ tự khóa và nguyên tắc chung

SQL Server READ COMMITTED; dùng transaction ngắn và UPDLOCK/HOLDLOCK trên hàng tài nguyên, không chỉ đọc rồi kiểm tra ở Java. Khóa phạm vi có thể dùng `sp_getapplock` theo tài nguyên nghiệp vụ, transaction-owned. Khi nhiều tài nguyên cùng loại, khóa theo ID tăng dần.

Thứ tự logic: **phạm vi lịch/chuyên khoa-ngày → assignment/slot/hold → Appointment/Encounter → ClinicalOrder → Invoice/line → Payment/RefundRequest**. Mọi command phải gom đủ ID trước khi khóa và theo cùng thứ tự; không callback thanh toán khóa Invoice trước Order trong khi expiry làm ngược lại. Không giữ transaction trong lúc gọi MoMo, tạo PDF, upload hoặc xuất CSV.

- Retry deadlock hữu hạn với cùng idempotency key, không tạo nghiệp vụ lần hai.
- Lỗi giữa các bước rollback toàn bộ dữ liệu cục bộ. External API không rollback cùng DB; cần retry/đối soát dựa trên PaymentRequest/Event đã lưu.
- Không tin số tiền, patient_id hoặc status do client gửi. doctor_id trực tiếp là tùy chọn: nếu có, server xác nhận đúng assignment công bố, chuyên khoa/ngày/ca, sức chứa và giá; nếu không có thì server tự phân theo D04.
- Trước mỗi thao tác cần hạn, so sánh UTC hiện tại từ cùng nguồn DB; không dựa vào job đã kịp cập nhật status hay chưa.

## Transaction theo use case

### TX01 — Đăng ký và cấp tài khoản

Đăng ký công khai chỉ nhận dữ liệu Patient; server cố định account_type=PATIENT và role PATIENT. Tạo Patient, Account và AccountRole nguyên tử. Admin cấp Staff với account_type=STAFF và các role nội bộ hợp lệ; role `DEPARTMENT_HEAD` bắt buộc đi cùng `DOCTOR`. Kiểm tra quyền admin trước ghi. Không cho API cập nhật hồ sơ thay account_type hoặc liên kết sang nhóm khác.

### TX02 — Công bố và thay cấu hình lịch

Khóa staff/ngày và room/ngày liên quan; kiểm tra lịch giao nhau bằng `a.start < b.end AND b.start < a.end`. Room CONSULTATION không hai bác sĩ đồng thời; LAB cho nhiều nhân viên cùng phòng nhưng không một người hai nơi. Không giao assignment ONLINE/ONSITE/LAB của cùng staff. ONLINE chỉ sinh các slot 20 phút trọn vẹn trong khoảng làm; dư cuối khoảng không mở. Assignment ONSITE chiếm toàn ca và sức chứa >0. Kiểm tra vai trò/chuyên khoa/khoa/phòng và giá hiệu lực trước PUBLISHED.

P25.d: mở cùng API `/api/head/schedules` cho trưởng khoa LAB theo nhiệm kỳ, không cấp quyền công bố mặc định cho SYSTEM_ADMIN. LAB dùng WorkAssignment.mode=LAB, chuyên khoa/sức chứa NULL, giờ theo ShiftDefinition; trước công bố kiểm lại LAB_STAFF còn hiệu lực, Staff hoạt động và phân khoa phủ ngày, phòng LAB cùng khoa có RoomService/CLS hoạt động. Không kiểm giá khám hoặc sinh slot cho LAB. Batch ngày/ca và audit cùng transaction; publish lặp không thêm audit/slot. PUBLISHED không được thêm/xóa phân công.

Các lệnh ghi đợt lịch/phân công lấy transaction application lock `suncare:work-schedule-mutation` trước khóa Schedule → Staff/Room (ID tăng dần) → Assignment; sau đó kiểm chồng với các đợt đã công bố. Một cơ sở, số thao tác điều phối nhỏ: khóa chung này tuần tự hóa riêng lệnh ghi lịch, tránh deadlock giữa hai draft trong truy vấn kiểm chồng; không áp dụng cho thao tác tiếp nhận CLS/khám. LAB bỏ kiểm độc quyền phòng nhưng vẫn kiểm độc quyền thời gian Staff giữa mọi mode. Lỗi hoặc audit thất bại rollback toàn bộ; không đổi mẫu ca khi công bố.

Theo D24, phòng ONLINE cũng là tài nguyên có `room_id`: kiểm tra không có hai assignment giao nhau trên cùng phòng ONLINE khi công bố. Migration V15 giữ V1–V14 bất biến, bổ sung loại phòng ONLINE và cập nhật CHECK để assignment ONLINE bắt buộc có `room_id`; V16 yêu cầu assignment ONLINE gắn ca sáng hoặc chiều từ ShiftDefinition. Mỗi ca là một assignment và chỉ sinh slot 20 phút trọn vẹn trong giờ ca; chọn cả ngày ONLINE tạo hai assignment, không sinh slot giờ nghỉ trưa. Theo D26/D27, trưởng khoa có thể chọn chính xác các cặp ngày/ca trong cùng một mode, kể cả qua nhiều tuần; danh sách `workSlots` được lưu trong cùng transaction, không mở rộng thành mọi tổ hợp ngày × ca. Nếu một ô lỗi thì rollback toàn bộ.

Nếu đã có Appointment hoặc hold ACTIVE, chặn sửa khoảng giờ, mode, staff, specialty hoặc giảm capacity dưới lượt đã đặt. Không tự điều chuyển người bệnh. Thay danh mục chỉ ảnh hưởng lần tạo mới; bản cũ giữ ID/snapshot.

### TX03 — Đặt trực tiếp và phân bác sĩ

Khóa chuyên khoa/ngày/ca để serialize việc cân bằng và giành chỗ. Nếu request có doctor_id, tìm assignment đã công bố của bác sĩ đó đúng chuyên khoa/ngày/ca, với bác sĩ active/có giá và còn capacity; từ chối nếu không khớp. Nếu doctor_id không có, chọn assignment theo tỷ lệ lượt đặt/sức chứa thấp nhất; hòa theo Staff.code. Khóa assignment được dùng để bảo vệ sức chứa khi một assignment phục vụ nhiều chuyên khoa. Chỉ tính Appointment BOOKED/COMPLETED/NO_SHOW vào số lượt, không Encounter hoặc Invoice join. Tạo Appointment và Encounter PLANNED, event và audit cùng transaction. Retry request dùng CommandReceipt, không dùng Audit correlation thay khóa idempotency và không dựa vào double-click UI.

### TX04 — Giữ slot online

Khóa chuyên khoa/ngày/giờ khi tự phân. Bác sĩ được chọn phải có slot công bố, đủ chuyên khoa và giá. Nếu không chọn, đếm Appointment online không hủy trong ngày Việt Nam và chọn người ít nhất, hòa mã. Loại slot đã có SlotReservation hợp lệ; hold ACTIVE quá hạn được expire dưới khóa trước khi tái cấp.

Tạo BookingHold ACTIVE với giá snapshot, SlotReservation (UQ slot), Invoice phí khám ISSUED và line. Chưa có Appointment/Encounter. Commit rồi tạo yêu cầu MoMo từ PaymentRequest bền vững; retry dùng merchant_request_key không tạo yêu cầu thu khác. Nếu không tạo được QR vẫn giữ hạn gốc 5 phút; không tự kéo dài.

### TX05 — Callback/đối soát MoMo và thu tiền mặt

1. Xác minh theo tài liệu chính thức nhà cung cấp trước khi coi là thành công: chữ ký, merchant, request/order, currency, amount, trạng thái; không tin redirect frontend. Lưu event đã lược bí mật; invalid/unknown không tạo Payment.
2. Tra toàn bộ nguồn invoice/order/hold rồi khóa đúng thứ tự chung. Unique provider transaction và command key bảo vệ callback lặp, cả khi event key khác nhau cho cùng giao dịch.
3. Ghi Payment thực thu đúng một lần. Với invoice hợp lệ, phân bổ theo InvoiceLine.line_no, đủ dòng trước rồi đến dòng tiếp; chỉ phân bổ tối đa số dư hợp lệ. Phần tiền thừa không phân bổ, tạo RefundRequest OVERPAYMENT.
4. Online booking: chỉ CONFIRMED khi hold còn ACTIVE, now < expires_at, reservation vẫn thuộc hold và đủ giá. Tạo Appointment + Encounter, event, allocation và chuyển hold cùng transaction. Nếu tiền đến muộn: ghi Payment nhưng không allocate vào dòng phí khám đã hủy, không tạo lịch; tạo RefundRequest LATE_PAYMENT toàn khoản.
5. CLS: khi đủ tiền lần đầu ghi fully_paid_at, snapshot validity_days=10 và expires_at=paid_at+10 ngày; Order READY. Không tạo queue tự động.
6. Tiền mặt: CASHIER được cấp quyền, kiểm tra số dư và command key trong transaction. Quyết định Cashier2026-11-26: tiền mặt phải bằng toàn bộ khoản cần thanh toán hợp lệ sau khóa; thiếu trả FULL_PAYMENT_REQUIRED, vượt bị từ chối. Không cho tiền mặt cho hold online. Kiểm tra replay trước chính sách mới để vẫn xác minh được khoản cũ, không nhận tiền lần nữa. Giữ PaymentAllocation theo từng dòng và không sửa lịch sử thu một phần; nếu gặp dữ liệu cũ, giao dịch mới chỉ được thu hết phần hợp lệ còn lại. Thanh toán MoMo phát sinh sau khi tiền mặt đã thu đủ phải hoàn, không ghi doanh thu hai lần cho cùng khoản phải thu.

PaymentEvent xử lý lỗi có thể retry; event APPLIED không thực hiện lại. Không chuyển Payment sang FAILED khi giao dịch đã CONFIRMED; cần refund nếu tiền đã thu. Provider event key là khóa adapter nội bộ theo khả năng cổng, không khẳng định MoMo có trường cùng tên.

### TX06 — Hủy online

Khóa slot/hold, Appointment/Encounter rồi invoice/payment. Kiểm tra ONLINE, BOOKED, PLANNED và `now <= starts_at - 24h`. Đổi Appointment/Encounter CANCELLED, xóa reservation, ghi event. Dòng phí khám được chuyển CANCELLED; tạo RefundRequest theo từng allocation nguồn để hoàn đủ thực thu đúng một lần. Không sửa Payment hoặc số tiền/nội dung hóa đơn gốc; chỉ cập nhật metadata hủy của dòng phí khám. Yêu cầu hủy lặp trả kết quả cũ. Không có endpoint đổi lịch, không cho DELETE Appointment.

### TX07 — Lập hóa đơn và thu bổ sung

Bác sĩ phụ trách tạo Invoice draft cho cùng Patient/Encounter; chọn các Order chưa có line, cùng Encounter, đang có hiệu lực. Lấy giá CLS tại lúc lập chỉ định và giữ ổn định bằng draft line trong cùng transaction tạo Order; Invoice đầu có phí khám trực tiếp theo Appointment.examination_amount. Chỉ phát hành hóa đơn khi tổng và snapshot đầy đủ. Khi cần thu ngay, bác sĩ phát hành draft đang có; sau phát hành, CLS mới vào invoice draft bổ sung. InvoiceLine.order_id UQ chống thu cùng Order hai lần.

Trực tiếp chỉ một phí khám trên toàn bộ invoice của Encounter. Online kiểm tra phí từ hold invoice, không thêm line phí khám. Phát hành -> commit -> tạo QR request cho số dư. QR không là chứng nhận đã thu; bản in có thể cũ, giao diện thanh toán phải kiểm tra trạng thái request hiện hành.

### TX08 — Có mặt, hoãn và bắt đầu CLS

P25: UI chỉ có thao tác **Tiếp nhận**, không có check-in độc lập. Xác nhận đúng bệnh nhân và bệnh nhân có mặt trước khi gửi lệnh. Khóa theo thứ tự Encounter → Staff → ClinicalOrder → khóa idempotency. Khóa Staff giữ tới commit để kiểm trạng thái Staff nhất quán khi nhiều request từ các tab/thiết bị; cho phép một Staff nhận nhiều chỉ định khác nhau. Kiểm tra LAB_STAFF còn hiệu lực, Staff hoạt động, khoa/phòng hỗ trợ service, WorkSchedule PUBLISHED và phân công LAB trong giờ trực, StaffDepartment còn hiệu lực; Invoice ISSUED, InvoiceLine ACTIVE và allocation trừ hoàn thực tế đủ tiền; READY và now < expires_at.

Check-in nội bộ và tiếp nhận cùng transaction: ghi ClinicalQueueEntry ACCEPTED với checked_in_by (Account), accepted_by (Staff), các thời điểm; chuyển READY → QUEUED → ACCEPTED, ghi hai ClinicalOrderEvent và audit. Một queue active/order theo unique index V7; mỗi Staff được nhiều queue ACCEPTED/STARTED của các Order khác nhau (quyết định 2026-11-28). Lỗi phải rollback queue/status/event/audit/receipt. Kiểm rowversion nhị phân qua Base64 và idempotency key; replay cùng actor/nội dung không tạo thêm queue/event.

Bắt đầu chỉ khi nhân viên đã nhận tại chính phòng đó, Order ACCEPTED; kiểm lại phòng/ca/quyền/tiền/hạn dưới cùng khóa trước khi ghi started_at, IN_PROGRESS và queue STARTED. Thời gian lấy từ SQL Server sau khi lấy khóa. Tại expires_at hoặc sau hạn phải từ chối. Đã bắt đầu trong hạn vẫn được tiếp tục sau hạn; không START lần nữa. Reload/đăng nhập lại truy CSDL, giữ công việc hiện tại ngay cả khi ca kết thúc; ngoài ca chỉ đọc, không tiếp nhận/bắt đầu. P25 không có hoàn thành tạm.

Hàng chờ hiển thị READY đủ tiền/còn hạn trong phòng đang trực, không có queue active, thứ tự fully_paid_at rồi ID; ghim ACCEPTED/IN_PROGRESS của chính Staff lên trước, kể cả ở phòng khác. Không trả chỉ định nhân viên khác đang xử lý. Thống kê ACCEPTED/IN_PROGRESS tính toàn phòng. requested_room_id là phòng ưu tiên; phòng nhận thực tế phải cùng khoa thực hiện và hỗ trợ service.

P26 (quyết định 2026-11-28): không có nút hoãn thủ công. Mốc ngày là 00:00 Asia/Saigon; dùng created_at của Order để phân chỉ định từ ngày trước, checked_in_at để xác định queue cũ. Tác vụ tự động mỗi 60 giây và khi tải hàng chờ/thống kê ở phòng đang trực dùng cùng service chuyển ngày. Mỗi Order một transaction ngắn, khóa Encounter → Order; đọc lại tiền/hạn/started_at/trạng thái sau khóa. Chỉ đóng queue WAITING/ACCEPTED ngày trước DEFERRED và trả Order READY nếu chưa bắt đầu, đủ tiền, còn hạn, Encounter còn IN_PROGRESS/WAITING_CLS. Nếu READY chưa từng vào queue thì không sinh queue. Chuyển Encounter IN_PROGRESS → WAITING_CLS một lần có event/audit SYSTEM; không thay mốc tiền/hạn, Appointment hoặc snapshot. Lỗi rollback queue/Order/Encounter/event/audit. Lệnh START dùng cùng khóa Encounter; ACCEPTED từ ngày trước bị chặn và yêu cầu tiếp nhận lại kể cả tác vụ chuyển ngày chưa chạy. Đã started_at thì không chuyển. Quay lại xác nhận có mặt và dùng accept P25, queue mới ACCEPTED; unique active/order, rowversion và idempotency giữ nguyên. Queue DONE không được mở lại. Lab không tự đưa Encounter WAITING_CLS về IN_PROGRESS; đó là quyết định bác sĩ.

### TX09 — Hết hạn hoặc hủy CLS

Job lấy batch có fully_paid_at, started_at NULL, expires_at <= now, status READY/QUEUED/ACCEPTED. Khóa Encounter/Order rồi kiểm tra lại: nếu đã IN_PROGRESS thì bỏ qua. Hủy EXPIRED, đóng queue, chuyển InvoiceLine CANCELLED và tạo yêu cầu hoàn theo allocation. Unique idempotency key theo Order + nguồn allocation ngăn hoàn lặp. Không hoàn dòng phí khám hoặc order khác. Một giao dịch thất bại rollback cả hủy Order/hủy InvoiceLine/refund request.

Bác sĩ hủy chuyên môn trước tiếp nhận theo quy tắc tương tự; Order chưa trả tiền cũng hủy dòng InvoiceLine nếu đã phát hành. Draft chưa phát hành có thể bỏ line, ghi audit. Không hủy Order IN_PROGRESS bằng luồng thường. Encounter không tự COMPLETED khi job hủy.

P29.a giữ cả dòng DRAFT bằng trạng thái CANCELLED để không mất lịch sử; tổng gốc Invoice và amount/snapshot không đổi, net charge dòng hủy bằng0. Validate phát hành cho phép dòng CLS CANCELLED khi liên kết đúng Order đã hủy, vẫn kiểm dòng còn lại; hủy cập nhật Invoice rowversion. API bác sĩ chỉ nhận PATIENT_REQUEST/CLINICAL_DECISION, note bắt buộc, Encounter IN_PROGRESS/WAITING_CLS và Order PENDING_PAYMENT/READY/QUEUED, chưa started_at/result/queue đã tiếp nhận. Khóa Appointment→Encounter→Order→command→Invoice, chung Encounter với Lab/thu tiền. RefundRequest mới theo từng allocation bằng allocation.amount trừ tổng amount các request đã có (bao gồm đang chờ); không trừ actual Refund thêm lần nữa. Order/queue WAITING/InvoiceLine/refund requests/event/audit/receipt nguyên tử, replay đúng actor/key/body kiểm quyền hiện hành trước khi trả kết quả. P29.a chưa bật job hết hạn hoặc chi hoàn.

P29.b tái sử dụng phần ghi hủy/refund với nguồn SYSTEM, không nới API bác sĩ. Batch tối đa100 theo expires_at/id, mỗi Order một transaction REQUIRES_NEW; khóa Encounter→Order→Invoice và kiểm lại bằng giờ SQL sau khi đợi khóa. Chỉ xử lý đã có fully_paid_at, started_at NULL, READY/QUEUED/ACCEPTED và expires_at<=SYSUTCDATETIME; không kết quả hoặc queue STARTED/DONE. Đóng WAITING/ACCEPTED thành EXPIRED, dòng ORDER_EXPIRED; event/audit và requested_by/cancelled_by SYSTEM dùng actor NULL. Không giữ transaction cả batch; lỗi một Order rollback rồi tiếp tục Order khác. Trạng thái CANCELLED và unique key request hoàn theo Order+allocation chống worker/job lặp. Job opt-in SUNCARE_CLS_EXPIRY_ENABLED=true, mặc định tắt để source reload không tự ghi main; chu kỳ60 giây. Đã bắt đầu trong hạn vẫn lưu/hoàn thành kết quả sau hạn; không tự kết thúc Encounter/Appointment hoặc chi Refund. Kết quả kiểm chứng và giới hạn ghi tại PROGRESS.md.

### TX10 — Kết quả và hoàn tất khám

Phát hành result khóa Order và các version. Xác nhận cùng Order, nội dung có báo cáo hoặc chỉ số hợp lệ; bản IMAGING cần kết luận, LAB cần ít nhất một chỉ số hoặc báo cáo văn bản. Ghi actor/time, chuyển Order COMPLETED lần đầu và đóng queue. Sau PUBLISHED khóa sửa content/value/attachment; đính chính tạo successor duy nhất, lý do bắt buộc.

P27.e: xác nhận và phát hành lần đầu là2 command riêng DRAFT→CONFIRMED→PUBLISHED. Khóa Encounter→Staff→Order→ResultVersion dùng chung với lưu nháp/ảnh SQL. Xác nhận kiểm chỉ số active/đúng dịch vụ/kiểu, ký confirmed_by/at và khóa nội dung/ảnh ngay ở CONFIRMED; phát hành giữ snapshot đã ký, không lấy catalog mới thay nội dung. Phát hành ký published_by/at, đổi Order/queue/event/audit/receipt trong cùng transaction; lỗi rollback toàn bộ. Không tự hoàn tất/mở lại Encounter hoặc Appointment. START trong hạn vẫn được hoàn thành sau hạn. CommandReceipt kiểm quyền/chủ sở hữu trước replay, retry đúng key/body/actor không ghi lại kể cả qua ca; ghi mới phải đúng ca/phòng. Đính chính và review không thuộc2 API này.

Review tham chiếu đúng result version/order/Encounter. Hoàn tất khóa Encounter, Orders, invoice liên quan (gồm hold invoice) và kiểm tra lại chẩn đoán FINAL, tất cả current published result đã review hoặc Order đã hủy, không draft prescription, mọi outstanding=0. Chuyển Encounter và Appointment COMPLETED nguyên tử. Nếu published correction đến sau hoàn tất, giữ trạng thái và ghi review bổ sung, không tự mở lại hoặc tự xóa chẩn đoán.

P28.a chỉ ghi review: khóa Appointment→Encounter→Order→ResultVersion→command, kiểm lại role/Account/Staff và bác sĩ phụ trách. INSERT ClinicalReview kiểm Order cùng Encounter, PUBLISHED hiện hành, rowversion và Order COMPLETED; dùng UQ(encounter_id,result_version_id) hiện có. Review + audit + receipt trong cùng transaction, lỗi rollback toàn bộ, không sửa ResultVersion/ResultValue/ảnh/Order/queue/Encounter/Appointment. Replay kiểm quyền và liên kết trước receipt, đúng key/actor/body trả cùng review kể cả sau hoàn tất hoặc có version mới; key khác cùng assessment/actor trả cùng review và thêm receipt, không thêm audit. Assessment khác bị409, không ghi đè. DRAFT successor không thay current published; bản mới PUBLISHED cần review mới. P28.a chưa mở command đính chính, review bổ sung sau hoàn tất hoặc điều kiện hoàn tất khám có CLS.

P28.c tái sử dụng complete P23 cho ONSITE: khóa Appointment→Encounter, khóa tập Order theo Encounter và bản PUBLISHED mới nhất/review của từng Order, rồi kiểm FINAL/đơn DRAFT/hóa đơn/phân bổ. Order chưa hoàn tất hoặc thiếu review hiện hành trả CLINICAL_RESULTS_NOT_REVIEWED; CANCELLED bỏ qua kết quả, nhưng dòng thu ACTIVE chưa được hủy vẫn phải trả đủ. Hóa đơn gồm nguồn Encounter và hold liên kết Appointment; RefundRequest đang chờ không là khoản phải thu. Complete chỉ từ IN_PROGRESS, cập nhật hai trạng thái/event/audit nguyên tử; retry trạng thái COMPLETED trả lại completed_at, không thêm event. Bác sĩ chủ động gọi start với presenceConfirmed=true để tiếp tục WAITING_CLS→IN_PROGRESS, event/audit cùng transaction, giữ snapshot và started_at cũ. Review/Lab không tự thực hiện chuyển đổi này. UI complete có CLS thuộc P28.d; chưa mở workflow đính chính.

### Đơn thuốc — phạm vi P22.b.1

P22.units/V22: trước khi tạo/lưu phải kiểm Drug active có đủ dose_unit/dispensing_unit dưới cùng khóa Drug; lưu hai snapshot vào PrescriptionItem cùng các trường cũ. Phát hành kiểm snapshot hai đơn vị đã đầy đủ; DRAFT legacy thiếu phải lưu xác nhận lại. Đổi đơn vị danh mục không tự thay snapshot đã lưu, không dùng dữ liệu mới của Drug để suy đơn vị cho ISSUED cũ. Không có quy đổi số lượng tự động giữa hai đơn vị khác nhau.

Khóa Appointment → Encounter → command idempotency → Prescription → các Drug theo ID tăng dần. Kiểm tra DOCTOR và bác sĩ phụ trách trước replay; lệnh ghi mới chỉ khi Appointment BOOKED/Encounter IN_PROGRESS. Tạo mới kiểm tra bản làm việc hiện có dưới khóa Encounter, khóa Drug tăng dần rồi tạo đơn/dòng/snapshot/lời dặn/audit/receipt nguyên tử. POST nhận body có1–100 dòng; không lưu đơn rỗng theo P22.UI.validation ngày2026-11-27. Lưu thay toàn bộ dòng DRAFT cùng transaction, kiểm rowversion Prescription và lấy snapshot từ Drug còn sử dụng. Không tính liều hoặc số lượng thay bác sĩ.

Phát hành kiểm DRAFT/ít nhất một dòng hợp lệ/thuốc active/không đơn ISSUED khác, cập nhật status/issued_at và giữ snapshot đã lưu. Khóa Encounter và unique index V8 cùng chống phát hành trùng. ISSUED không có API sửa/xóa. Bỏ nháp xóa riêng PrescriptionItem và Prescription DRAFT sau kiểm version, giữ audit/receipt; lỗi phải rollback cả dòng/đơn.

Audit và CommandReceipt(resource_type=Prescription) cùng transaction với đơn/dòng. Cùng key/payload/tài khoản replay trước kiểm trạng thái/version/thuốc để retry sau commit vẫn thành công; quyền/chủ sở hữu luôn kiểm lại. Bỏ nháp replay từ receipt dù tài nguyên đã xóa. Retry lệnh cũ không tự tạo lại tài nguyên đã bỏ. Không tự hoàn tất lượt khám hoặc phát sinh tiền.

### TX11 — Hoàn tiền thủ công

Quyết định P30 ngày2026-11-30: chỉ CASHIER có REFUND_PROCESS được ghi nhận chi CASH, không duyệt riêng; SYSTEM_ADMIN chỉ audit. Refund.external_reference bắt buộc mã phiếu biên nhận có ký nhận, trim1–150 ký tự; evidence_file_id NULL, chưa upload bằng chứng. Backend phải từ chối MANUAL_TRANSFER hoặc file bằng chứng trong phạm vi v1, dù schema có sẵn cột/enum dự phòng. PROCESSING là đang xử lý, không là đã duyệt/đã chi. Retry ghi nhận cùng khoản đã giao tiền, không thực hiện giao tiền lần nữa khi mất phản hồi. Không thay schema hoặc dùng ảnh MEDICAL làm bằng chứng PAYMENT.

Khóa RefundRequest và Payment nguồn. Tổng yêu cầu hoàn chưa được giải quyết không vượt số tiền còn có thể hoàn; LINE_CANCELLED còn bị giới hạn theo allocation của dòng đã hủy tương ứng. Tiền chi được ghi bằng Refund với bằng chứng/reference và command key; tổng chi không vượt request và tổng refund/payment không vượt Payment.amount. Hoàn thất bại không tạo dòng Refund thành công. COMPLETED khi đủ số tiền; mọi lần chi được audit. Không gọi API tự hoàn MoMo trong v1.

## Bổ sung kỹ thuật bắt buộc: CommandReceipt

Để request retry không tạo lại lịch/hóa đơn/hoàn tiền, dùng bảng `CommandReceipt`: `id bigint IDENTITY PK`, `account_id? FK Account`, `command_type varchar(60)`, `idempotency_key varchar(100)`, `request_hash char(64)`, `resource_type varchar(60)`, `resource_id bigint`, `created_at datetime2(3)`. UNIQUE(command_type,idempotency_key); key gắn identity phía server, không cho đọc kết quả command của tài khoản khác. Cùng key khác hash trả xung đột, không ghi nghiệp vụ. Ghi receipt cùng transaction thành công; lỗi rollback không để receipt thành công giả. Hold/payment/refund vẫn giữ key tại bảng nguồn để đối soát.

## Ảnh CLS lưu SQL Server — quyết định 2026-11-29

- FileObject.binary_data VARBINARY(MAX) + ResultAttachment hiện có; không Cloudinary/Base64/URL công khai cho CLS. JPG/JPEG/PNG, tối đa5 MiB/ảnh và5 ảnh/ResultVersion, ảnh không bắt buộc. Binary chỉ qua API nội dung có xác thực, không nằm trong JSON danh sách.
- Backend kiểm quyền trước giải mã MultipartFile, đối chiếu MIME/đuôi với định dạng thật, kích thước, giải mã/re-encode bỏ metadata/payload ngoài ảnh. Giới hạn an toàn25 triệu pixel để tránh ảnh nén gây cạn bộ nhớ; kiểm cả kích thước đầu vào và sau chuẩn hóa. Xử lý ảnh ngoài transaction SQL.
- Trong transaction: khóa Encounter→Staff→Order→ResultVersion, kiểm lại LAB_STAFF hoạt động/người phụ trách/phòng/ca/Order-queue, DRAFT và rowversion. Đếm ảnh dưới khóa trước INSERT để không vượt5 khi cạnh tranh. Ghi bytes/FileObject/liên kết/audit/idempotency cùng transaction; lỗi rollback toàn bộ, không có tệp mồ côi ở ngoài SQL. START hợp lệ vẫn được tiếp tục sau hạn.
- Xóa chỉ DRAFT và đúng version, gỡ liên kết rồi xóa FileObject khi không còn tham chiếu. CONFIRMED/PUBLISHED khóa upload/xóa; đọc ảnh vẫn cần quyền theo ResultVersion. Không ghi đè ảnh, không đính chính ở P40.a. Phát hành P27.e và EMR P41 phải tiếp tục dùng cùng kiểm quyền, không đưa binary vào danh sách hoặc lộ draft.
- P39 avatar là phạm vi riêng bên dưới, không phải phụ thuộc bắt buộc để lưu ảnh CLS bằng SQL. V25 không thay Patient/Staff/avatar hay các bảng nghiệp vụ P25–P27.

## Upload avatar Cloudinary — P39, chưa triển khai trong P40.a

- Patient.avatar_url và Staff.avatar_url lưu link HTTPS trả về sau upload thành công, public_id lưu để quản lý asset. NULL nghĩa chưa có ảnh, UI dùng ảnh mặc định; không lưu binary/base64 vào SQL Server.
- Nhân viên sửa ảnh bản thân, bệnh nhân sửa ảnh bản thân; admin được cập nhật ảnh staff. Các quy tắc avatar này không áp dụng cho ảnh CLS đã chuyển sang lưu SQL ở phần trên.
- Upload ngoài transaction DB. Backend kiểm tra asset thuộc upload được cấp quyền, loại tệp/kích thước và URL thuộc cấu hình Cloudinary của dự án; không tin URL bất kỳ do client gửi. Sau thành công mới transaction ghi URL/public_id. Ghi DB thất bại thì ghi log để dọn asset mồ côi.
- Thay avatar: upload mới → cập nhật DB có kiểm tra version → dọn ảnh cũ sau commit nếu không còn tham chiếu. Không xóa asset y tế của version cũ khi đính chính. Cấu hình giới hạn dung lượng/định dạng và cloud được chốt khi triển khai.
- Metadata Cloudinary cũ của FileObject vẫn được bảo toàn; ảnh CLS SQL không có URL Cloudinary và không xuất binary vào CSV thống kê.

## Chỉ mục đề xuất

- Index FK dùng JOIN và kiểm tra quan hệ; không index mọi cột văn bản.
- WorkAssignment(staff_id,starts_at,ends_at), (work_date,mode,specialty_id,shift_id); OnlineSlot(assignment_id,starts_at).
- Appointment(onsite_assignment_id,status), (doctor_id,visit_mode,status), (patient_id,booked_at DESC); BookingHold(status,expires_at).
- ClinicalOrder(status,expires_at) INCLUDE(started_at,encounter_id); ClinicalOrder(encounter_id); ClinicalQueueEntry(room_id,status,checked_in_at).
- ResultVersion(order_id,status,version_no DESC); ClinicalReview(encounter_id,result_version_id).
- Invoice(patient_id,issued_at), Invoice(encounter_id), InvoiceLine(invoice_id); Allocation(invoice_line_id), Payment(invoice_id,paid_at), Refund(request_id,refunded_at), RefundRequest(status,requested_at).
- AuditEvent(entity_type,entity_id,occurred_at), CommandReceipt unique command key.

Kiểm tra execution plan với dữ liệu giả ở giai đoạn SQL rồi mới chốt INCLUDE/phân trang/index. Không có tuyên bố hiệu năng khi chưa chạy SQL Server.
