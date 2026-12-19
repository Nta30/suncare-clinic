# 04 — Trạng thái và phân quyền

> **Khôi phục hai bước2026-12-07:** Bổ sung public POST /api/auth/verify-reset-otp. Endpoint này cần OTP đúng, còn hạn/attempt và kiểm lại chủ thể không SYSTEM_ADMIN, email/version. Chỉ khi thành công mới trả token đặt mật khẩu ngẫu nhiên; hash token thay hash OTP, không gia hạn. POST reset-password bắt buộc token này, không còn nhận OTP trực tiếp; xác minh/lưu đều chống replay và giữ kiểm quyền dưới khóa. Client chỉ được nhận email đã che, tài khoản không đủ điều kiện dùng phản hồi cùng dạng và mask giả; không trả cờ accountExists.

> **Reset mật khẩu2026-12-07:** POST /api/auth/forgot-password và /api/auth/reset-password nhận request không đăng nhập; public route không có nghĩa được đặt mật khẩu tùy ý. Cần challenge/OTP hợp lệ, email hồ sơ và Account version còn khớp, Account ACTIVE và profile active. SYSTEM_ADMIN bị loại ở cả issue và redeem. Mọi lỗi OTP dùng phản hồi chung, không khóa Account; thành công thu hồi AuthToken của đúng chủ thể. Xác thực SMTP không tạo quyền admin hoặc thay role/trạng thái tài khoản.

> **Ảnh CLS, 2026-12-07:** Ảnh mới lưu Cloudinary authenticated; không thay quyền/trạng thái khi đổi storage. LAB đúng người phụ trách/phòng/ca và DRAFT mới upload/xóa; CONFIRMED/PUBLISHED bất biến. Bác sĩ phụ trách chỉ đọc đúng kết quả công bố, patient chỉ đọc đúng hồ sơ được công bố của mình. Mọi nội dung qua API bytes kiểm quyền; không trả URL provider/signed URL cho frontend. Ảnh SQL cũ vẫn đọc được.

> **Doctor Portal — thứ tự khám, quyết định 2026-12-06:** Không CLS: khám lâm sàng → chẩn đoán/điều trị → viện phí → kiểm tra hoàn tất. Có CLS: khám → chỉ định → phát hành hóa đơn và trả đủ mọi khoản phải thu của Encounter → WAITING_CLS → LAB → review đủ phiên bản PUBLISHED hiện hành → xác nhận tiếp tục khám (giữ snapshot) → FINAL/điều trị/đơn tùy chọn → hoàn tất. API tiếp nhận/start LAB, tiếp tục WAITING_CLS, ghi FINAL và tạo/lưu/phát hành đơn kiểm tra các điều kiện tương ứng; hủy đơn nháp vẫn giữ chức năng hiện có. Chỉ định CANCELLED hợp lệ không đòi kết quả. Sau khi trả đủ, viện phí chỉ còn truy cập để xem, không bắt buộc làm lại; không tự tạo hóa đơn/khoản thu/đơn khi điều hướng. Giữ kiểm tra hoàn tất, phiên bản/review/snapshot/idempotency; đơn thuốc và in đơn không bắt buộc. Quy tắc mới áp dụng request tiếp theo, không tự sửa lịch sử hoặc đổi Encounter cũ hàng loạt.

> **Quyết định đặt khám cùng ngày, 2026-12-06:** Bệnh nhân được đặt ca ONSITE hôm nay trước khi chính ca đó kết thúc, kể cả ca đã bắt đầu. Điều kiện thời gian: now UTC < WorkAssignment.ends_at; đúng thời điểm kết thúc trở đi không tìm/đặt được. Ca sáng hết giờ không được đặt dù ca chiều còn mở. Ngày quá khứ vẫn bị chặn; giữ lịch công bố/ACTIVE, quyền, chuyên khoa/phòng/giá/sức chứa/chống trùng. Backend lọc lúc tìm, chọn ứng viên và kiểm lại tại INSERT; replay booking đã commit giữ nguyên kết quả, không tạo booking mới sau hạn. Không đổi giờ ca hoặc dữ liệu lịch đã công bố.


> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


## Hợp đồng đích R01 — 2026-12-04

Khám online/video và hoàn tiền là OUT_OF_SCOPE. Các dòng mang nhãn này chỉ truy vết schema cũ, không cấp quyền vận hành. Sau khi thu bất kỳ tiền nào, không tài khoản nào được chủ động hủy CLS; SYSTEM vẫn hủy khi hết 10 ngày mà chưa bắt đầu. F02 đã chốt giữ dòng đã thanh toán và hiển thị CLS hết hạn/hủy. F03 (MoMo thừa/muộn), F04 (hoàn tất trường hợp ngoại lệ) đã chốt tại [docs01](01-nghiep-vu.md); không suy ra cách xử lý từ code cũ.

Bản in hóa đơn trực tiếp/CLS có QR MoMo; chỉ hệ thống xác minh đã thu. Chuẩn bị QR phục vụ in phải kiểm quyền hóa đơn và phạm vi bác sĩ/thu ngân tại backend; chưa coi API cashier hiện tại đã đáp ứng quyền in của bác sĩ. Không mở quyền thu tiền cho bác sĩ hoặc bệnh nhân.

## Ma trận chuyển trạng thái

Mọi chuyển trạng thái kiểm tra lại dưới khóa, có event/audit trong cùng transaction. Không cho client gửi status tùy ý bằng API cập nhật chung.

| Đối tượng | Từ → đến | Chủ thể và điều kiện |
|---|---|---|
| WorkSchedule | DRAFT → PUBLISHED hoặc CANCELLED | P14.a đích, chưa code/schema: trưởng khoa hiện tại đúng khoa và nhiệm kỳ phủ đợt. Nháp CRUD; CANCELLED giữ lịch sử. PUBLISHED không về nháp, chỉ điều chỉnh assignment không phụ thuộc, thời gian chỉ cảnh báo/xác nhận P14.b; không hủy đợt đã công bố. Kết thúc tính theo thời gian. |
| WorkAssignment | ACTIVE → CANCELLED; replacement tạo ACTIVE mới | P14.a đích, chưa code/schema: nháp được sửa có version/audit; PUBLISHED không phụ thuộc ở mọi thời điểm, cảnh báo/xác nhận P14.b, lý do/audit/mapping replaces bắt buộc; không đổi chủ Encounter/queue. Bản CANCELLED không cấp quyền trực hoặc chiếm chỗ. |
|BookingHold — OUT_OF_SCOPE | ACTIVE → CONFIRMED | Không có hành động trong phạm vi đích; chỉ giữ lịch sử bất biến. |
|BookingHold — OUT_OF_SCOPE | ACTIVE → EXPIRED | Không có hành động trong phạm vi đích; chỉ giữ lịch sử bất biến. |
|Appointment — OUT_OF_SCOPE | BOOKED → CANCELLED | Không có hành động trong phạm vi đích; chỉ giữ lịch sử bất biến. |
| Appointment | BOOKED → NO_SHOW | Bác sĩ phụ trách sau thời điểm hẹn/ca kết thúc và chưa bắt đầu; lý do bắt buộc; không tự hoàn tiền. |
| Appointment | BOOKED → COMPLETED | SYSTEM cùng transaction hoàn tất Encounter. Không có chuyển đổi slot/bác sĩ. |
| Encounter | PLANNED → IN_PROGRESS | Bác sĩ phụ trách xác minh có mặt; trực tiếp chưa cần trả phí. Chụp tiền sử/dị ứng. |
| Encounter | IN_PROGRESS → WAITING_CLS | Bác sĩ khi còn chỉ định chưa kết thúc; P26 cho phép hệ thống tự chuyển khi có CLS từ ngày trước đủ tiền/còn hạn/chưa bắt đầu (quyết định 2026-11-28), ghi event/audit SYSTEM. |
| Encounter | WAITING_CLS → IN_PROGRESS | Bác sĩ tiếp tục đánh giá khi có kết quả hoặc quyết định chuyên môn; lab không tự bắt đầu khám. |
| Encounter | IN_PROGRESS → COMPLETED | Có FINAL diagnosis, mọi order COMPLETED và current published version đã review hoặc CANCELLED; không còn khoản phải thu; không còn đơn DRAFT. Không bắt buộc đơn. |
| Encounter | PLANNED → CANCELLED/NO_SHOW | Theo transaction Appointment tương ứng; không cho bệnh nhân hủy Encounter đang khám. |
| ClinicalOrder | PENDING_PAYMENT → READY | SYSTEM khi phân bổ đủ nguyên giá và chưa hủy; ghi fully_paid_at, validity_days, expires_at đúng một lần. |
| ClinicalOrder | READY → QUEUED | CASH/MoMo: check-in nội bộ của lệnh Tiếp nhận, LAB_STAFF đúng phòng/ca xác nhận có mặt; nguyên tử với ACCEPTED. SePay, quyết định2026-12-06: SYSTEM tự tạo WAITING queue khi đủ tiền toàn Encounter, còn hạn và có phòng LAB active đúng khoa hỗ trợ dịch vụ; không cần xác nhận có mặt, chưa gán staff. Ưu tiên requested room hợp lệ, sau đó theo mã phòng/id; thiếu phòng giữ READY và cảnh báo. |
| ClinicalOrder | QUEUED → ACCEPTED | Cùng transaction Tiếp nhận, lưu queue ACCEPTED; Staff chưa có queue ACCEPTED/STARTED khác dưới khóa Staff. Không có action check-in riêng trên UI. Queue WAITING do SePay SYSTEM tạo được cập nhật tại chỗ, không INSERT queue thứ hai; chưa yêu cầu xác nhận có mặt, vẫn kiểm phòng/ca/quyền/tiền/hạn/version, ghi staff tiếp nhận thực tế. |
| ClinicalOrder | ACCEPTED → IN_PROGRESS | Nhân viên đã nhận, kiểm tra lại còn hạn và tiền; queue ACCEPTED → STARTED; ghi started_at. |
| ClinicalOrder | QUEUED/ACCEPTED → READY | P26 tự đóng queue ngày trước DEFERRED khi chưa bắt đầu, đủ tiền/còn hạn; không đổi hạn, ghi event/audit SYSTEM. |
| ClinicalOrder | IN_PROGRESS → COMPLETED | Lab phát hành kết quả đầu tiên; queue STARTED → DONE. |
| ClinicalOrder | PENDING_PAYMENT → CANCELLED | Chỉ bác sĩ phụ trách, chưa thu bất kỳ tiền nào và chưa bắt đầu; giữ kiểm tra trước tiếp nhận. Lý do bắt buộc, khóa Order/Invoice/Allocation; hủy dòng chưa thu nguyên tử, không hoàn tiền. |
| ClinicalOrder | READY/QUEUED/ACCEPTED → CANCELLED | SYSTEM khi now >= expires_at (10 ngày từ fully_paid_at), started_at NULL; đóng queue EXPIRED. Không hoàn tiền. Không tự đồng nhất hủy Order với hủy dòng đã trả; giữ dòng đã thanh toán/charge/phân bổ, hiển thị CLS hết hạn/hủy theo F02 đã chốt tại docs01. |
| ResultVersion | DRAFT → CONFIRMED → PUBLISHED | Lab có quyền và đang phụ trách; nội dung hợp lệ, ký actor/time. Không tự tạo order. |
| ResultVersion | Published cũ → thêm DRAFT mới | Lab tạo successor, lý do đính chính bắt buộc, version tăng; bản cũ bất biến. Chưa phát hành mới thì bản cũ vẫn hiện hành. |
| Prescription | DRAFT → ISSUED | Bác sĩ phụ trách; có ít nhất một thuốc, dose/frequency/route/duration/quantity hợp lệ. Sau phát hành bất biến. |
| Invoice | DRAFT → ISSUED | Bác sĩ phụ trách; có line và tổng khớp, chốt snapshot. |
| Invoice | DRAFT → VOID | Người lập khi chưa phát hành. ISSUED không VOID; hủy từng InvoiceLine và giữ số tiền gốc, không giảm giá. |
| InvoiceLine | ACTIVE → CANCELLED | Hủy dòng CLS chưa thu trong transaction hủy chỉ định hợp lệ; giữ amount/snapshot/audit, không ACTIVE lại. Dòng đã thu hết hạn giữ nguyên, chỉ hiển thị CLS hết hạn/hủy (F02 đã chốt); không sinh RefundRequest/Refund. |
| PaymentRequest | CREATED → PENDING → SUCCEEDED/FAILED/EXPIRED | SYSTEM xác minh kết quả; EXPIRED có thể được đối soát thành SUCCEEDED nếu thực thu muộn, nhưng không tự khôi phục booking. |
|RefundRequest — OUT_OF_SCOPE | REQUESTED → PROCESSING → COMPLETED | Không có hành động trong phạm vi đích; chỉ giữ lịch sử bất biến. |

ClinicalOrder hết hạn không có nghĩa kết quả bệnh lý hết giá trị; hạn ở đây chỉ là hạn thực hiện dịch vụ theo yêu cầu đồ án. Bản sửa kết quả không mở lại Order/Encounter đã hoàn tất. Tạo ClinicalReview mới để ghi bác sĩ đọc bản sửa.

P22.UI.validation: UI gọi DRAFT là “Chưa phát hành”, ISSUED là “Đã phát hành”. “Chưa lưu/Đã lưu/Có thay đổi chưa lưu” là trạng thái dữ liệu trên giao diện, không phải enum mới. Mở vùng soạn chưa tạo đơn trong CSDL; lần lưu đầu tạo đơn có thuốc nguyên tử. Hủy kê đơn chưa lưu chỉ bỏ nội dung local; đã lưu DRAFT thì DELETE có rowversion/idempotency. ISSUED không hủy/sửa.

## Quyền và phạm vi dữ liệu

Ký hiệu: “của mình” với bác sĩ là Appointment.doctor_id = staff của tài khoản; với bệnh nhân là patient_id. Trưởng khoa luôn có cả role `DOCTOR` và `DEPARTMENT_HEAD`. Hai role mở quyền hành động; `DepartmentHeadAssignment` còn hiệu lực giới hạn quyền theo khoa và nhiệm kỳ. Admin quản trị cấu hình không mặc nhiên được sửa hồ sơ y tế.

| Hành động | Patient | Doctor | Lab | Head | Cashier | Admin |
|---|---|---|---|---|---|---|
| Tự đăng ký/đổi thông tin cá nhân | Bản thân | Thông tin cho phép | Thông tin cho phép | Thông tin cho phép | Thông tin cho phép | Cấp/khóa tài khoản staff |
|Đặt/hủy online hợp lệ — OUT_OF_SCOPE | Của mình | — | — | — | — | Không có hành động trong phạm vi đích; chỉ giữ lịch sử bất biến. |
| Đặt trực tiếp | Của mình | — | — | — | — | — |
| Xem hồ sơ y tế | Của mình, đã công bố | Lịch sử Patient có Encounter mình phụ trách | Tối thiểu cần cho order thuộc khoa/phòng trực | Tổng hợp khoa và Encounter mình phụ trách; không mặc nhiên toàn bệnh án | Chỉ định danh và khoản thu | Không mặc nhiên nội dung bệnh án |
| Khám/chẩn đoán/kê đơn/review | — | Của mình | — | Encounter mình phụ trách theo role DOCTOR | — | — |
| Tạo/hủy CLS chuyên môn | — | Lượt mình; hủy chỉ khi chưa thu tiền, chưa bắt đầu và trước tiếp nhận | — | Chỉ theo DOCTOR phụ trách cùng điều kiện | — | — |
| Check-in/hoãn/tiếp nhận/kết quả | — | Xem tiến độ | Đúng khoa, phòng, lịch trực | — | — | — |
| Lập/in hóa đơn | Xem/in của mình | Lượt khám mình phụ trách | — | Lượt khám mình phụ trách theo role DOCTOR | Xem/in phục vụ thu | Xem phục vụ thống kê |
| Xác nhận tiền mặt | — | — | — | — | Có | — |
| Xác nhận MoMo | Không ai thao tác thủ công; chỉ hệ thống xác minh callback/đối soát | — | — | — | — | — |
|Xử lý hoàn tiền — OUT_OF_SCOPE | Xem tiến độ của mình | — | — | — | CASHIER + REFUND_PROCESS; chỉ CASH, mã biên nhận bắt buộc, không duyệt riêng | Không có hành động trong phạm vi đích; chỉ giữ lịch sử bất biến. |
| Phân lịch/công bố | — | Xem của mình | Xem của mình | Trong khoa CLINICAL hoặc LAB được giao, nhiệm kỳ phải phủ đợt lịch; LAB phân cho LAB_STAFF | — | Gán phân khoa/nhiệm kỳ và quản trị danh mục, không tự có quyền công bố |
| Giá/danh mục/role | — | — | — | — | — | Có |
| Danh mục thuốc (P22.a) | — | — | — | — | — | CATALOG_MANAGE xem/tạo/sửa/ngừng sử dụng; không sửa snapshot đơn thuốc |
| API đơn thuốc (P22.b.1) | — | Đọc danh mục active; xem đơn của mình; tạo/lưu/phát hành/bỏ DRAFT khi Encounter IN_PROGRESS | — | Theo role DOCTOR và bác sĩ phụ trách | — | Không mặc nhiên có quyền kê đơn |
| Danh mục chất gây dị ứng | — | Chọn chất có sẵn hoặc ghi chú chất khác trong lượt khám phụ trách | — | Theo quyền DOCTOR của lượt khám phụ trách | — | CATALOG_MANAGE tạo/sửa/ngừng áp dụng mã và tên; không tự có quyền sửa dị ứng bệnh nhân |
| CSV | — | Lượt khám mình | — | Lịch/lượt khám/CLS/workload khoa | Hóa đơn/thu | Thống kê toàn cơ sở |

Permission gợi ý: `APPOINTMENT_CREATE_SELF`, `ENCOUNTER_WRITE_ASSIGNED`, `RESULT_WRITE_ASSIGNED`, `INVOICE_ISSUE_ASSIGNED`, `CASH_RECEIVE`, `SCHEDULE_PUBLISH_DEPARTMENT`, `REPORT_EXPORT_SELF`, `REPORT_EXPORT_DEPARTMENT`, `REPORT_EXPORT_BILLING`, `REPORT_EXPORT_ALL`, `ACCOUNT_MANAGE`, `CATALOG_MANAGE`.

Backend luôn ghép quyền hành động với điều kiện row-level, không chỉ ẩn nút UI. Không cấp `DEPARTMENT_HEAD` nếu thiếu `DOCTOR`; không thu hồi `DOCTOR` trước khi thu hồi `DEPARTMENT_HEAD`. Khóa tài khoản hoặc thu hồi role có hiệu lực ở request tiếp theo. Tài khoản đa role dùng hợp quyền hành động nhưng không mở rộng vượt phạm vi dữ liệu của từng hành động. File y tế cũng kiểm tra chủ sở hữu/phân công; không suy quyền từ biết ID.

**P14.a, 2026-12-05:** xem [hợp đồng phân lịch](implementation/STAFF_SCHEDULING_CONTRACT.md) mục4/7. Người kế nhiệm quản lý trong khoa hiện đang phụ trách, giữ actor cũ; hết nhiệm kỳ không mở quyền lịch sử khoa. Quản lý phòng/X thuộc CATALOG_MANAGE, không cấp quyền công bố hoặc bệnh án. X>1 không mở quyền xem bệnh nhân của bác sĩ/LAB khác. Cảnh báo tác động lịch không được trì hoãn khóa tài khoản/thu hồi quyền bảo mật. G1–G3 đã chốt tại P14.b: CONSULTATION tối đa1 bác sĩ đồng thời, LAB theo X; phân lịch quá khứ/hiện tại/tương lai cần cảnh báo/xác nhận khi đã bắt đầu/kết thúc, vẫn giữ quyền/nhiệm kỳ/phụ thuộc.

### Ảnh CLS — P40.a, quyết định 2026-11-29

Ảnh SQL thuộc ResultVersion qua ResultAttachment. Chỉ LAB_STAFF đang hoạt động và đúng accepted_by/phòng được đọc qua /api/lab; không suy quyền từ biết fileId. Upload/xóa yêu cầu DRAFT, ca/phân khoa/phòng hỗ trợ và Order IN_PROGRESS/queue STARTED; kiểm rowversion và quyền Backend. CONFIRMED/PUBLISHED khóa mọi thay đổi ảnh. Đọc ngoài ca của người đang phụ trách theo P27.c, phản hồi bytes có Cache-Control:no-store và nosniff. Không mở quyền ảnh cho PATIENT/DOCTOR/admin ở P40.a; P41 sẽ kiểm chủ sở hữu/bác sĩ đúng phạm vi và chỉ công bố bản PUBLISHED. Không đính chính trong bước này.

### Bác sĩ đọc/review kết quả CLS — P28.a (2026-11-29)

Các API `/api/doctor/encounters/{id}/clinical-results` chỉ cho DOCTOR có Account/Staff đang hoạt động và đúng Appointment.doctor_id. List/detail/ảnh chỉ trả ResultVersion PUBLISHED thuộc ClinicalOrder của đúng Encounter; không dựa vào biết resultId/fileId, không lộ DRAFT/CONFIRMED. Ảnh SQL dùng cùng FileObject/ResultAttachment P40.a, chỉ đọc bytes có no-store/nosniff; không có URL công khai, không cấp quyền sửa ảnh hoặc kết quả. Đây là quyền đọc phục vụ review trong Encounter phụ trách, chưa mở EMR cho bệnh nhân hoặc bác sĩ khác ở P41.

POST review yêu cầu nhận xét, rowversion kết quả đã đọc và Idempotency-Key. Review mới chỉ khi Encounter IN_PROGRESS/WAITING_CLS, Appointment BOOKED, Order COMPLETED và result là bản PUBLISHED hiện hành. Bản PUBLISHED cũ vẫn đọc được cùng review cũ, nhưng không nhận review mới khi đã có bản phát hành mới hơn. Review đã ghi bất biến; retry đúng nội dung trả cùng review, không ghi đè bằng key mới. Không phụ thuộc ca Lab/phòng thực hiện để bác sĩ đọc kết quả. Không tự chuyển WAITING_CLS, hoàn tất hoặc mở lại Encounter/Appointment. Sau hoàn tất chỉ cho đọc và replay command review đã thành công; review bổ sung cho đính chính sau hoàn tất thuộc bước riêng khi chốt quy trình.

### Phạm vi lịch sử khám (2026-11-25)

GET `/api/doctor/encounters/{contextId}/history` và `/{previousId}` yêu cầu DOCTOR. Context phải thuộc Appointment.doctor_id của Staff đang đăng nhập; target phải cùng Patient, khác context và COMPLETED. Không đạt trả 404; role sai trả 403. Đọc chéo bác sĩ qua context này không mở quyền GET/PUT clinical trực tiếp của lượt khám khác. Chỉ trả ISSUED/PUBLISHED, không draft/tệp. API tra cứu `/api/doctor/diagnosis-concepts` chỉ cho DOCTOR; danh mục không trao quyền ghi Encounter. FINAL bắt buộc concept hợp lệ; phân quyền/rowversion/idempotency hiện hành tiếp tục áp dụng.
### Bổ sung truy vấn viện phí bác sĩ theo Encounter (2026-11-26)

`GET /api/doctor/encounters/{id}/billing-summary` yêu cầu DOCTOR và Appointment.doctor_id đúng Staff của tài khoản; khóa nguồn Appointment → Encounter như đọc hóa đơn P20, không mở phạm vi bác sĩ khác/thu ngân/admin. Chỉ trả tổng quan phí và hóa đơn/thanh toán; không trả chỉ số số dư, không ghi dữ liệu hoặc cập nhật vòng đời.

POST lập/phát hành hóa đơn hiện có giữ nguyên kiểm tra trạng thái, idempotency và rowversion. Bác sĩ không được gọi POST thu tiền; API /api/cashier/invoices và cash-payments vẫn chỉ CASHIER. PAID/PARTIAL/UNPAID/NOT_DUE/NOT_APPLICABLE trong DTO mới là trạng thái trình bày tính từ dữ liệu, không phải enum mới trên Invoice hoặc Payment. ISSUED không tự xác nhận đã thu.

Lượt GET bác sĩ không hiển thị số dư. Quyết định Cashier tiếp theo ngày2026-11-26 đã chốt bỏ thu mới một phần: CASHIER chỉ xác nhận toàn bộ khoản cần thanh toán hợp lệ của hóa đơn, dưới khóa và kiểm tra idempotency; xem TX05. Bác sĩ vẫn không được thu tiền. Payment/Allocation lịch sử không sửa; replay vẫn trả khoản cũ.

GET Cashier /invoices/search và /invoices/{id}/detail chỉ CASHIER, DOCTOR/PATIENT bị403. Tra cứu CCCD không mở thêm quyền đọc số định danh; danh sách/chi tiết mới không trả CCCD. Thu toàn bộ vẫn khóa nguồn Appointment→Encounter→Invoice→command, kiểm tra idempotency trước khi xét chính sách số tiền mới. Không cấp quyền thu tiền cho bác sĩ hoặc admin.
