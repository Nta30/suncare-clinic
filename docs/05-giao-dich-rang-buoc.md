# 05 — Ràng buộc, giao dịch và chỉ mục

> **Bổ sung SePay/VietQR, 2026-12-06:** Nhận webhook HMAC-SHA256 với raw body/timestamp, tách TEST/LIVE. Transaction khóa mã event SePay → mutex phân lịch → Appointment/Encounter → ClinicalOrder → Invoice → mã giao dịch ngân hàng, sau đó Payment/Event/Allocation và SYSTEM queue/audit. Chỉ ACK200 sau commit; lỗi không ACK thành công giả. Khởi tạo SQL transaction trước applock khi JDBC chưa thực sự bắt đầu transaction. Dedupe bằng PaymentEvent.provider_event_key và Payment(method,provider_transaction_ref)/idempotency_key hiện có; bank reference có thể rỗng theo giao thức, khi đó dùng ID SePay. Phân bổ không vượt công nợ từng dòng; giữ toàn bộ thực thu và phần chưa phân bổ để đối soát ngoài hệ thống. Nhánh SePay tự xếp READY → QUEUED/WAITING khi hết phải thu toàn Encounter, còn hạn và có phòng hỗ trợ hợp lệ, không tạo nhân viên hoặc xác nhận bệnh nhân có mặt giả. Không có phòng giữ READY/cảnh báo. Tiếp nhận cập nhật chính queue WAITING đó, giữ unique active queue/order; CASH/MoMo giữ luồng tiếp nhận hiện hữu. Xem [hướng dẫn SePay](implementation/SEPAY_SETUP.md).

> **Quyết định đặt khám cùng ngày, 2026-12-06:** Bệnh nhân được đặt ca ONSITE hôm nay trước khi chính ca đó kết thúc, kể cả ca đã bắt đầu. Điều kiện thời gian: now UTC < WorkAssignment.ends_at; đúng thời điểm kết thúc trở đi không tìm/đặt được. Ca sáng hết giờ không được đặt dù ca chiều còn mở. Ngày quá khứ vẫn bị chặn; giữ lịch công bố/ACTIVE, quyền, chuyên khoa/phòng/giá/sức chứa/chống trùng. Backend lọc lúc tìm, chọn ứng viên và kiểm lại tại INSERT; replay booking đã commit giữ nguyên kết quả, không tạo booking mới sau hạn. Không đổi giờ ca hoặc dữ liệu lịch đã công bố.


> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


## Hợp đồng đích R01 và phần phải thiết kế lại

Tài liệu này quy định nghiệp vụ đích; code/schema hiện tại vẫn có online và hoàn tiền. TX01/03/07/08 giữ nghiệp vụ trực tiếp; TX02 chỉ công bố ONSITE/LAB, không sinh OnlineSlot. TX04/TX06/TX11 OUT_OF_SCOPE. Các mô tả hold/refund còn trong ràng buộc SQL hoặc TX05/TX10 bên dưới là cơ chế baseline cần loại khỏi runtime, không là yêu cầu mới.

**TX05 điều chỉnh:** MoMo chỉ thanh toán hóa đơn trực tiếp/CLS qua QR trên bản in. Chuẩn bị request ngoài transaction gọi nhà cung cấp; ghi request theo idempotency/khóa hóa đơn, không sửa request đã phát hành. Callback/query phải xác minh chữ ký, merchant/request/amount/currency, ghi PaymentEvent và thực thu hợp lệ đúng một lần; không dựa redirect/ảnh chụp. Khóa chung với CASH, không phân bổ vượt số phải thu và không tạo hoàn tiền. F03 đã chốt: tiền muộn vẫn phân bổ nếu invoice còn đủ điều kiện nhận; phần thừa/không phân bổ giữ chứng cứ để đối soát và xử lý ngoài hệ thống, không module ngoại lệ hoặc hoàn tiền. Nghiệm thu nhánh ngoại lệ theo F03 đã chốt; không tạo module quản lý ngoại lệ. Không giữ transaction khi gọi MoMo hoặc tạo bản in.

**TX10 điều chỉnh:** FINAL + mọi Order hoàn thành/đã hủy + kết quả hiện hành được review + không nợ/không đơn DRAFT; không cần đơn thuốc. Không tạo điều kiện chờ workflow hoàn tiền. CLS đã trả hết hạn giữ dòng đã thu và Order hủy hợp lệ; MoMo thừa chưa phân bổ không chặn Complete nếu các điều kiện trên đạt, không coi tiền thừa là doanh thu dịch vụ hoặc đã được xử lý ngoài hệ thống. Phải giữ phép tính thực thu/thực chi lịch sử chính xác khi bỏ join Refund trong tương lai.

## Bảo vệ dữ liệu tại SQL Server

R03.a đã tách TX05 khỏi book/confirm/expire hold và producer hoàn tiền. IPN được kiểm HMAC/merchant; query dùng request ký HMAC và response HTTPS đối chiếu merchant/order/query ID. Khớp request/amount mới tự Allocation; signed mismatch vẫn lưu Event và thực thu đúng invoice nếu xác định được, unknown order chỉ Event REVIEW không tạo invoice giả. Event được commit trước settlement, lỗi hạch toán rollback toàn bộ Payment/Allocation/READY/audit nhưng giữ receipt để retry. Phân bổ có khóa nguồn dùng chung CASH và lock theo provider transaction, giữ unique SQL; tiền dư không có workflow trong hệ thống. Giới hạn nghiệm thu QR/V27/Sandbox và các kết quả cụ thể ở PROGRESS.md R03.a, không suy từ việc tạo được QR mock.

| Cơ chế | Áp dụng |
|---|---|
| PK/FK | Tất cả quan hệ trong từ điển; FK chứng từ/khám không ON DELETE CASCADE. Bảng nối có thể xóa có kiểm soát khi thu hồi quyền. |
| CHECK | Account XOR Patient/Staff theo type; Invoice bắt buộc Encounter trong phạm vi đích (XOR Hold là schema baseline cần contract); Appointment trực tiếp; thời gian end>start; amount>0, quantity>0; numeric/text của ResultValue XOR; status nằm trong miền; mốc nullable nhất quán. |
| UNIQUE | Code; login_name chuẩn hóa; idempotency key; provider transaction; Encounter.appointment_id; InvoiceLine.order_id filtered; số phiên bản kết quả; line_no theo chứng từ. |
| Filtered UNIQUE | Account.patient_id/staff_id khác NULL; Invoice.hold_id khác NULL; một Appointment không CANCELLED/slot; một queue đang WAITING/ACCEPTED/STARTED/order; một result DRAFT hoặc CONFIRMED/order; một FINAL primary diagnosis/Encounter; một ISSUED prescription/Encounter. Các bộ trạng thái nhiều giá trị có thể cần cột active nullable được transaction duy trì nếu filter DDL không hỗ trợ biểu thức mong muốn. |
| Backend + transaction | Role/type khớp; phạm vi khoa; chống giao khoảng lịch/giá/phân công; sức chứa; đúng Patient/Encounter; tổng tiền; một phí khám/Encounter; một kết quả successor; chuyển trạng thái; điều kiện hoàn tất. |
| Bất biến | Không UPDATE/DELETE Payment, Allocation, Refund, Event; Invoice/line đã phát hành giữ nguyên nội dung và số tiền; chỉ cho chuyển dòng ACTIVE sang CANCELLED kèm metadata hủy và audit. Result/đơn đã phát hành chỉ đọc. Tài khoản ứng dụng không có quyền sửa ngoài lối ghi được kiểm soát. |

Không dùng CHECK để kiểm tra bảng khác hoặc ngày hiện tại; không dùng UNIQUE đơn thuần để chống giao khoảng. Chặn hard delete lịch sử, dùng is_active cho danh mục. FK nullable dùng filtered UNIQUE để tránh giới hạn NULL của UNIQUE SQL Server.

## Thứ tự khóa và nguyên tắc chung

SQL Server READ COMMITTED; dùng transaction ngắn và UPDLOCK/HOLDLOCK trên hàng tài nguyên, không chỉ đọc rồi kiểm tra ở Java. Khóa phạm vi có thể dùng `sp_getapplock` theo tài nguyên nghiệp vụ, transaction-owned. Khi nhiều tài nguyên cùng loại, khóa theo ID tăng dần.

Thứ tự logic: **phạm vi lịch/chuyên khoa-ngày → assignment → Appointment/Encounter → ClinicalOrder → Invoice/line → Payment/Allocation**. Mọi command phải gom đủ ID trước khi khóa và theo cùng thứ tự; không callback thanh toán khóa Invoice trước Order trong khi expiry làm ngược lại. Không giữ transaction trong lúc gọi MoMo, tạo PDF, upload hoặc xuất CSV.

- Retry deadlock hữu hạn với cùng idempotency key, không tạo nghiệp vụ lần hai.
- Lỗi giữa các bước rollback toàn bộ dữ liệu cục bộ. External API không rollback cùng DB; cần retry/đối soát dựa trên PaymentRequest/Event đã lưu.
- Không tin số tiền, patient_id hoặc status do client gửi. doctor_id trực tiếp là tùy chọn: nếu có, server xác nhận đúng assignment công bố, chuyên khoa/ngày/ca, sức chứa và giá; nếu không có thì server tự phân theo D04.
- Trước mỗi thao tác cần hạn, so sánh UTC hiện tại từ cùng nguồn DB; không dựa vào job đã kịp cập nhật status hay chưa.

## Transaction theo use case

### TX01 — Đăng ký và cấp tài khoản

Đăng ký công khai chỉ nhận dữ liệu Patient; server cố định account_type=PATIENT và role PATIENT. Tạo Patient, Account và AccountRole nguyên tử. Admin cấp Staff với account_type=STAFF và các role nội bộ hợp lệ; role `DEPARTMENT_HEAD` bắt buộc đi cùng `DOCTOR`. Kiểm tra quyền admin trước ghi. Không cho API cập nhật hồ sơ thay account_type hoặc liên kết sang nhóm khác.

### TX02 — Công bố và thay cấu hình lịch

**Hợp đồng đích P14.a/b, 2026-12-05:** [STAFF_SCHEDULING_CONTRACT.md](implementation/STAFF_SCHEDULING_CONTRACT.md) mục4–6 là đặc tả mới; chưa code/migration. DRAFT CRUD/bỏ đợt sang CANCELLED; PUBLISHED chỉ điều chỉnh assignment chưa có phụ thuộc ở mọi thời điểm, ca đã bắt đầu/kết thúc cảnh báo/xác nhận, replacement/audit/lý do, không sửa FK bệnh nhân/CLS hoặc tài chính. Version đợt tăng khi con đổi; mọi mutation mới có Idempotency-Key và If-Match theo hợp đồng. Preview không giữ chỗ, ghi phải kiểm lại dưới khóa.

Kiểm staff giao khoảng bằng `a.start < b.end AND b.start < a.end`; không một người hai nơi. Phòng kiểm đỉnh nhân viên đồng thời ≤ X riêng, khác capacity bệnh nhân; chạm biên kết thúc trước bắt đầu. G1 CONSULTATION tối đa1 bác sĩ đồng thời, LAB nhiều staff theo X; không tự điền phòng cũ. Kiểm khoa/role/chuyên khoa/phòng/ca/giá phủ ca. G2 cho phân lịch quá khứ/hiện tại/tương lai, không chặn vì ca đã bắt đầu/kết thúc; confirmNonFuture xác nhận cảnh báo, không bypass quyền/nhiệm kỳ/phụ thuộc/xung đột, không TEST mode. G3 chặn cấu hình/giảm X xung đột phần tương lai đã công bố, không sửa/hủy lịch cũ. Không slot; LAB không capacity bệnh nhân. Booking quá khứ và LAB accept/start ngoài giờ trực vẫn bị chặn theo luồng sử dụng lịch.

P25.d giữ API `/api/head/schedules` cho trưởng khoa LAB đúng nhiệm kỳ, SYSTEM_ADMIN không tự công bố. LAB mode=LAB, specialty/capacity bệnh nhân NULL, giờ chốt theo ShiftDefinition; kiểm lại LAB_STAFF/Staff/phân khoa phủ ngày, phòng cùng khoa có RoomService/CLS hoạt động. Không kiểm giá khám/sinh slot. Batch/audit/receipt cùng transaction. Quy tắc PUBLISHED chỉ đọc trước P14.a là baseline runtime; hợp đồng mới chỉ mở điều chỉnh không phụ thuộc ở mọi thời điểm theo P14.b sau triển khai/nghiệm thu riêng.

Các lệnh ghi đợt lịch/phân công lấy transaction application lock `suncare:work-schedule-mutation` trước khóa Schedule → Staff/Room (ID tăng dần) → Assignment; sau đó kiểm chồng với các đợt đã công bố. Một cơ sở, số thao tác điều phối nhỏ: khóa chung này tuần tự hóa riêng lệnh ghi lịch, tránh deadlock giữa hai draft trong truy vấn kiểm chồng; không áp dụng cho thao tác tiếp nhận CLS/khám. LAB bỏ kiểm độc quyền phòng nhưng vẫn kiểm độc quyền thời gian Staff giữa mọi mode. Lỗi hoặc audit thất bại rollback toàn bộ; không đổi mẫu ca khi công bố.

Đoạn khóa trên mô tả baseline. P14.a yêu cầu đối chiếu thứ tự khóa booking/LAB/catalog trước điều chỉnh PUBLISHED: application lock chỉ ghi lịch không tự chặn writer khác. Kiểm phụ thuộc dưới khóa chung với writer tương ứng; tranh booking–replace, LAB accept–replace, hạ X–publish phải có SQL Server IT hai connection. Room/Shift/giá/phân khoa thay đổi phải kiểm tác động; bảo mật khóa account/thu hồi role vẫn tức thì. Giữ giờ assignment làm nguồn hiển thị/kiểm trực; không đổi mẫu ca đè lịch đã chốt. G3 đã chốt: quản lý phòng cấu hình X, không tự backfill/hủy lịch; kiểm phần tương lai đã công bố trước giảm X.

Theo D26/D27, chọn chính xác các cặp ngày/ca trong ONSITE/LAB, lưu nguyên tử và rollback toàn bộ khi có ô lỗi. V15/V16 là migration lịch sử ONLINE, không sửa hoặc áp dụng lại để phục vụ scope mới.

Nếu đã có Appointment, chặn sửa khoảng giờ, mode, staff, specialty hoặc giảm capacity dưới lượt đã đặt. Không tự điều chuyển người bệnh. Thay danh mục chỉ ảnh hưởng lần tạo mới; bản cũ giữ ID/snapshot.

### TX03 — Đặt trực tiếp và phân bác sĩ

Khóa chuyên khoa/ngày/ca để serialize việc cân bằng và giành chỗ. Nếu request có doctor_id, tìm assignment đã công bố của bác sĩ đó đúng chuyên khoa/ngày/ca, với bác sĩ active/có giá và còn capacity; từ chối nếu không khớp. Nếu doctor_id không có, chọn assignment theo tỷ lệ lượt đặt/sức chứa thấp nhất; hòa theo Staff.code. Khóa assignment được dùng để bảo vệ sức chứa khi một assignment phục vụ nhiều chuyên khoa. Chỉ tính Appointment BOOKED/COMPLETED/NO_SHOW vào số lượt, không Encounter hoặc Invoice join. Tạo Appointment và Encounter PLANNED, event và audit cùng transaction. Retry request dùng CommandReceipt, không dùng Audit correlation thay khóa idempotency và không dựa vào double-click UI.

### TX04 — OUT_OF_SCOPE: giữ slot online

Không tạo Hold/Reservation/slot hoặc hóa đơn hold trong phạm vi đích. Giữ mã TX04 để truy vết; lịch sử và migration không bị xóa trong R01.

### TX05 — Callback/đối soát MoMo và thu tiền mặt

1. Xác minh chữ ký, merchant/request/order/amount/currency và trạng thái trước xác nhận. Lưu PaymentEvent đã lược bí mật; callback giả không tạo Payment. Callback/query chạy cùng một đường settlement.
2. Tra nguồn Invoice/Encounter/Order rồi khóa theo thứ tự chung; unique provider transaction và idempotency chống lặp kể cả event key khác nhau. Không giữ transaction khi gọi nhà cung cấp.
3. Ghi thực thu hợp lệ đúng một lần; phân bổ theo line_no tối đa phần phải thu. Không tạo booking hoặc hoàn tiền. Tiền muộn phân bổ khi Invoice ISSUED và dòng/Order còn đủ điều kiện; hết hạn request không tự chặn. Thừa/không thể phân bổ/sau CASH giữ bằng chứng, không tự phân bổ vượt, xóa tiền hoặc coi là doanh thu; phần thừa/không phân bổ giữ chứng cứ để đối soát và xử lý ngoài hệ thống, không tạo workflow nội bộ.
4. Đủ tiền CLS lần đầu chốt fully_paid_at, validity_days=10, expires_at và READY, không tự tạo queue. Giữ hạn lịch sử.
5. Chỉ CASHIER thu CASH toàn bộ khoản còn phải thu hợp lệ sau khóa; thiếu/vượt bị từ chối. Replay kiểm trước chính sách mới, không thu lần nữa; giữ phân bổ một phần lịch sử.
6. Event APPLIED không chạy lại; lỗi retry an toàn. Không chuyển Payment đã xác nhận thành FAILED để che thực thu. QR in hết hạn không chứng minh chưa nhận tiền; đối soát trước tạo request mới.

### TX06 — OUT_OF_SCOPE: hủy online

Không có API hủy online, giải phóng slot hoặc tạo hoàn tiền. Đặt lịch trực tiếp vẫn không cho bệnh nhân hủy/đổi.

### TX07 — Lập hóa đơn và thu bổ sung

Bác sĩ phụ trách tạo Invoice draft cho cùng Patient/Encounter; chọn các Order chưa có line, cùng Encounter, đang có hiệu lực. Lấy giá CLS tại lúc lập chỉ định và giữ ổn định bằng draft line trong cùng transaction tạo Order; Invoice đầu có phí khám trực tiếp theo Appointment.examination_amount. Chỉ phát hành hóa đơn khi tổng và snapshot đầy đủ. Khi cần thu ngay, bác sĩ phát hành draft đang có; sau phát hành, CLS mới vào invoice draft bổ sung. InvoiceLine.order_id UQ chống thu cùng Order hai lần.

Trực tiếp chỉ một phí khám trên toàn bộ invoice của Encounter. Phát hành -> commit -> tạo QR request cho số dư. QR không là chứng nhận đã thu; bản in có thể cũ, giao diện thanh toán phải kiểm tra trạng thái request hiện hành.

### TX08 — Có mặt, hoãn và bắt đầu CLS

P25: UI chỉ có thao tác **Tiếp nhận**, không có check-in độc lập. Xác nhận đúng bệnh nhân và bệnh nhân có mặt trước khi gửi lệnh. Khóa theo thứ tự Encounter → Staff → ClinicalOrder → khóa idempotency. Khóa Staff giữ tới commit để kiểm trạng thái Staff nhất quán khi nhiều request từ các tab/thiết bị; cho phép một Staff nhận nhiều chỉ định khác nhau. Kiểm tra LAB_STAFF còn hiệu lực, Staff hoạt động, khoa/phòng hỗ trợ service, WorkSchedule PUBLISHED và phân công LAB trong giờ trực, StaffDepartment còn hiệu lực; Invoice ISSUED, InvoiceLine ACTIVE và allocation trừ hoàn thực tế đủ tiền; READY và now < expires_at.

Check-in nội bộ và tiếp nhận cùng transaction: ghi ClinicalQueueEntry ACCEPTED với checked_in_by (Account), accepted_by (Staff), các thời điểm; chuyển READY → QUEUED → ACCEPTED, ghi hai ClinicalOrderEvent và audit. Một queue active/order theo unique index V7; mỗi Staff được nhiều queue ACCEPTED/STARTED của các Order khác nhau (quyết định 2026-11-28). Lỗi phải rollback queue/status/event/audit/receipt. Kiểm rowversion nhị phân qua Base64 và idempotency key; replay cùng actor/nội dung không tạo thêm queue/event.

Bắt đầu chỉ khi nhân viên đã nhận tại chính phòng đó, Order ACCEPTED; kiểm lại phòng/ca/quyền/tiền/hạn dưới cùng khóa trước khi ghi started_at, IN_PROGRESS và queue STARTED. Thời gian lấy từ SQL Server sau khi lấy khóa. Tại expires_at hoặc sau hạn phải từ chối. Đã bắt đầu trong hạn vẫn được tiếp tục sau hạn; không START lần nữa. Reload/đăng nhập lại truy CSDL, giữ công việc hiện tại ngay cả khi ca kết thúc; ngoài ca chỉ đọc, không tiếp nhận/bắt đầu. P25 không có hoàn thành tạm.

Hàng chờ hiển thị READY đủ tiền/còn hạn trong phòng đang trực, không có queue active, thứ tự fully_paid_at rồi ID; ghim ACCEPTED/IN_PROGRESS của chính Staff lên trước, kể cả ở phòng khác. Không trả chỉ định nhân viên khác đang xử lý. Thống kê ACCEPTED/IN_PROGRESS tính toàn phòng. requested_room_id là phòng ưu tiên; phòng nhận thực tế phải cùng khoa thực hiện và hỗ trợ service.

P26 (quyết định 2026-11-28): không có nút hoãn thủ công. Mốc ngày là 00:00 Asia/Saigon; dùng created_at của Order để phân chỉ định từ ngày trước, checked_in_at để xác định queue cũ. Tác vụ tự động mỗi 60 giây và khi tải hàng chờ/thống kê ở phòng đang trực dùng cùng service chuyển ngày. Mỗi Order một transaction ngắn, khóa Encounter → Order; đọc lại tiền/hạn/started_at/trạng thái sau khóa. Chỉ đóng queue WAITING/ACCEPTED ngày trước DEFERRED và trả Order READY nếu chưa bắt đầu, đủ tiền, còn hạn, Encounter còn IN_PROGRESS/WAITING_CLS. Nếu READY chưa từng vào queue thì không sinh queue. Chuyển Encounter IN_PROGRESS → WAITING_CLS một lần có event/audit SYSTEM; không thay mốc tiền/hạn, Appointment hoặc snapshot. Lỗi rollback queue/Order/Encounter/event/audit. Lệnh START dùng cùng khóa Encounter; ACCEPTED từ ngày trước bị chặn và yêu cầu tiếp nhận lại kể cả tác vụ chuyển ngày chưa chạy. Đã started_at thì không chuyển. Quay lại xác nhận có mặt và dùng accept P25, queue mới ACCEPTED; unique active/order, rowversion và idempotency giữ nguyên. Queue DONE không được mở lại. Lab không tự đưa Encounter WAITING_CLS về IN_PROGRESS; đó là quyết định bác sĩ.

### TX09 — Hủy CLS chưa thu và hết hạn CLS

- Bác sĩ phụ trách duy nhất được chủ động hủy: chưa thu bất kỳ tiền nào (kể cả phân bổ một phần lịch sử), chưa bắt đầu và trước tiếp nhận; bắt buộc lý do. Mọi tài khoản bị chặn hủy chủ động sau khi đã thu.
- SYSTEM tự hủy khi đủ 10 ngày từ fully_paid_at và started_at NULL; now >= expires_at không được START. Giữ hạn đã lưu của dữ liệu cũ; bắt đầu trong hạn vẫn được tiếp tục sau hạn.
- Khóa nguồn Appointment/Encounter → Order/Queue → Invoice/Line/Allocation theo thứ tự thống nhất với START và thanh toán; kiểm lại tiền, started_at và rowversion trong transaction, ghi event/audit/receipt nguyên tử.
- Hủy chưa thu: hủy dòng chưa thu cùng transaction. Hết hạn đã thu: hủy Order/đóng queue EXPIRED; giữ InvoiceLine đã thanh toán, charge/snapshot/phân bổ nguyên trạng và hiển thị CLS hết hạn/hủy theo F02 đã chốt tại docs01, R02.d đã loại producer hoàn khỏi expiry; scheduler vẫn opt-in và chưa bật DB chính.
- Không tạo RefundRequest/Refund. Job lặp không nhân event/queue; đua START chỉ một hướng thắng, rollback không để Order/Queue/Line lệch nhau. Không xóa chứng từ hoặc allocation lịch sử.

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

### TX11 — OUT_OF_SCOPE: hoàn tiền

Không có yêu cầu/duyệt/chi/xác nhận hoàn tiền hoặc quyền REFUND_PROCESS trong hệ thống đích. Không xây workflow thay thế. Refund/RefundRequest lịch sử phải đối chiếu và bảo toàn trước migration tiến; loại API không có nghĩa được xóa thực chi hoặc tự đánh dấu nghĩa vụ cũ COMPLETED.

## Bổ sung kỹ thuật bắt buộc: CommandReceipt

Để request retry không tạo lại lịch/hóa đơn/hoàn tiền, dùng bảng `CommandReceipt`: `id bigint IDENTITY PK`, `account_id? FK Account`, `command_type varchar(60)`, `idempotency_key varchar(100)`, `request_hash char(64)`, `resource_type varchar(60)`, `resource_id bigint`, `created_at datetime2(3)`. UNIQUE(command_type,idempotency_key); key gắn identity phía server, không cho đọc kết quả command của tài khoản khác. Cùng key khác hash trả xung đột, không ghi nghiệp vụ. Ghi receipt cùng transaction thành công; lỗi rollback không để receipt thành công giả. Hold/payment/refund vẫn giữ key tại bảng nguồn để đối soát.

## Ảnh CLS Cloudinary authenticated — quyết định 2026-12-07

- Ảnh mới dùng Cloudinary authenticated + FileObject metadata + ResultAttachment hiện có; không URL công khai/Base64 cho CLS. JPG/JPEG/PNG, tối đa5 MiB/ảnh và5 ảnh/ResultVersion, ảnh không bắt buộc. Giữ đọc FileObject.binary_data/database cũ. Nội dung chỉ qua API bytes có xác thực, không nằm trong JSON danh sách.
- Backend kiểm quyền trước giải mã MultipartFile, đối chiếu MIME/đuôi với định dạng thật, kích thước, giải mã/re-encode bỏ metadata/payload ngoài ảnh. Giới hạn an toàn25 triệu pixel để tránh ảnh nén gây cạn bộ nhớ; kiểm cả kích thước đầu vào và sau chuẩn hóa. Xử lý ảnh ngoài transaction SQL.
- Trước upload: transaction kiểm quyền/ca/phòng/trạng thái/version/giới hạn/idempotency và ghi AuditEvent CLINICAL_CLOUD_UPLOAD_PENDING chứa public_id ngẫu nhiên. Gọi provider ngoài transaction, không dùng tên bệnh nhân làm asset ID. Sau upload: khóa Encounter→Staff→Order→ResultVersion, kiểm lại mọi điều kiện và giới hạn5, ghi FileObject/liên kết/audit/receipt nguyên tử. Chỉ lưu URL HTTPS được xác minh thuộc cloud cấu hình và delivery type authenticated. START hợp lệ vẫn được tiếp tục sau hạn.
- Timeout/provider hoặc DB lỗi: không tuyên bố lưu thành công, giữ audit intent để đối soát; không xóa asset khi chưa rõ commit. Cùng key/hash đã commit replay kết quả cũ; asset dư do hai request đồng thời chỉ destroy ngoài transaction khi chắc không được tham chiếu. Xóa DRAFT: transaction gỡ liên kết, chuyển FileObject remote sang QUARANTINED; ngoài transaction destroy, sau xác nhận mới xóa metadata không tham chiếu. Destroy lỗi giữ metadata để xử lý lại, không mất dấu. Không có job tự dọn được bật trong bước này.
- CONFIRMED/PUBLISHED khóa upload/xóa; đọc ảnh LAB/bác sĩ/patient kiểm quyền và trạng thái trong transaction trước, tải bytes Cloudinary ngoài transaction qua URL ký có hạn chỉ backend biết. Kiểm lại kích thước/hash nội dung trước trả; không trả URL/token provider ra browser. Không ghi đè ảnh, không đính chính ở bước này.
- P39 avatar dùng cùng ba biến Cloudinary nhưng client/public asset riêng; không dùng avatar client public cho bệnh án. V25 vẫn hỗ trợ cả hai nhánh lưu trữ, không cần migration mới hoặc chuyển dữ liệu cũ.

## Upload avatar Cloudinary — P39, chưa triển khai trong P40.a

- Patient.avatar_url và Staff.avatar_url lưu link HTTPS trả về sau upload thành công, public_id lưu để quản lý asset. NULL nghĩa chưa có ảnh, UI dùng ảnh mặc định; không lưu binary/base64 vào SQL Server.
- Nhân viên sửa ảnh bản thân, bệnh nhân sửa ảnh bản thân; admin được cập nhật ảnh staff. Các quy tắc avatar này không thay quyền hoặc delivery type authenticated của ảnh CLS ở phần trên.
- Upload ngoài transaction DB. Backend kiểm tra asset thuộc upload được cấp quyền, loại tệp/kích thước và URL thuộc cấu hình Cloudinary của dự án; không tin URL bất kỳ do client gửi. Sau thành công mới transaction ghi URL/public_id. Ghi DB thất bại thì ghi log để dọn asset mồ côi.
- Thay avatar: upload mới → cập nhật DB có kiểm tra version → dọn ảnh cũ sau commit nếu không còn tham chiếu. Không xóa asset y tế của version cũ khi đính chính. Cấu hình giới hạn dung lượng/định dạng và cloud được chốt khi triển khai.
- Metadata Cloudinary cũ và ảnh CLS SQL vẫn được bảo toàn; không xuất bytes hoặc URL ký vào CSV thống kê.

## Chỉ mục đề xuất

- Index FK dùng JOIN và kiểm tra quan hệ; không index mọi cột văn bản.
- WorkAssignment(staff_id,starts_at,ends_at), (work_date,mode,specialty_id,shift_id); OnlineSlot(assignment_id,starts_at).
- Appointment(onsite_assignment_id,status), (doctor_id,visit_mode,status), (patient_id,booked_at DESC); BookingHold(status,expires_at).
- ClinicalOrder(status,expires_at) INCLUDE(started_at,encounter_id); ClinicalOrder(encounter_id); ClinicalQueueEntry(room_id,status,checked_in_at).
- ResultVersion(order_id,status,version_no DESC); ClinicalReview(encounter_id,result_version_id).
- Invoice(patient_id,issued_at), Invoice(encounter_id), InvoiceLine(invoice_id); Allocation(invoice_line_id), Payment(invoice_id,paid_at), Refund(request_id,refunded_at), RefundRequest(status,requested_at).
- AuditEvent(entity_type,entity_id,occurred_at), CommandReceipt unique command key.

Kiểm tra execution plan với dữ liệu giả ở giai đoạn SQL rồi mới chốt INCLUDE/phân trang/index. Không có tuyên bố hiệu năng khi chưa chạy SQL Server.

## R01.policy — tiêu chí transaction bổ sung

TX05: `SUM(Allocation của Payment) <= Payment.amount`, phân bổ mỗi dòng không vượt khoản còn phải thu dưới khóa chung CASH/MoMo. Payment ghi toàn bộ giao dịch đã xác minh, Allocation có thể rỗng. Cùng provider transaction từ IPN/query/retry chỉ một Payment; giao dịch thực khác nhau vẫn phải ghi riêng dù cùng invoice đã đủ tiền. Event receipt ghi trước settlement, lỗi settlement retry không nhân thu. Giao dịch không khớp nguồn không tự xác nhận; giữ dấu vết an toàn và query trước ghi. Không RefundRequest/Refund, không queue xử lý tiền thừa. Không tự áp dụng phần dư cho hóa đơn khác/phát sinh sau.

TX09: SYSTEM expiry giữ InvoiceLine đã thanh toán ACTIVE, amount/Allocation nguyên trạng; chỉ hủy Order/đóng queue và ghi event/audit nguyên tử. TX10: CLS hủy hợp lệ (kể cả expiry) không đòi review; các CLS còn lại phải COMPLETED + review hiện hành. Khi FINAL, hết phải thu và không đơn DRAFT, tiền thừa chưa phân bổ không chặn Complete; không đòi tổng Payment bằng tổng charge hoặc Payment phân bổ hết. Hoàn tất Encounter/Appointment cùng transaction. Thực chi lịch sử vẫn phải tính đúng, không xóa để làm test pass.
