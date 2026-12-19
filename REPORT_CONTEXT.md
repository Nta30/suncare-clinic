# Ngữ cảnh repository phục vụ báo cáo đồ án Suncare Clinic

## 0. Mốc khảo sát, nguồn và cách hiểu trạng thái

- Ngày khảo sát: 2026-12-05. Nhánh: `refactor/onsite-only`. HEAD: `74d8b497078e130321ab9d20ef3650291485e72c`.
- Đối tượng khảo sát là **working tree hiện tại**, gồm thay đổi chưa commit: Git ghi nhận190 mục trước khi tạo file này. Không được coi nội dung dưới đây là nội dung nguyên trạng của riêng commit HEAD. Mốc tham chiếu khôi phục lịch sử: P26 `12eb3f7`.
- Chỉ đọc tài liệu, cấu trúc, controller, phần code/config/SQL cần đối chiếu; không đọc toàn bộ source. Không chạy build/test, khởi động hệ thống, truy vấn DB hoặc gọi dịch vụ ngoài trong lượt khảo sát này.
- **Có code:** đã thấy thành phần triển khai; **có bằng chứng:** ledger ghi nhận kiểm thử ở phiên trước; **đang hoàn thiện:** còn phạm vi/kiểm chứng; **chưa triển khai:** chưa có đầu ra theo roadmap, kiểm tra module tương ứng chưa thấy; **loại khỏi scope:** không phải tính năng DONE. Không suy nghiệm thu thực tế từ tên file, trạng thái ledger hoặc build.

| Ký hiệu nguồn | Đường dẫn / nội dung |
|---|---|
| G | [AGENTS.md](AGENTS.md), hướng dẫn chung; còn các điểm cũ nêu ở mục10 |
| B1–B6 | [Nghiệp vụ](docs/01-nghiep-vu.md), [ERD](docs/02-erd.md), [từ điển dữ liệu](docs/03-tu-dien-du-lieu.md), [trạng thái/quyền](docs/04-trang-thai-phan-quyen.md), [transaction](docs/05-giao-dich-rang-buoc.md), [AT/báo cáo](docs/06-bao-cao-kiem-chung.md) |
| P / A | [PROGRESS.md](docs/implementation/PROGRESS.md), [ANDROID_PROGRESS.md](android/ANDROID_PROGRESS.md); kết quả lịch sử, không phải lần chạy mới |
| DB | [SCHEMA_PLAN.md](docs/database/SCHEMA_PLAN.md), SQL trong `backend/src/main/resources/db/migration/` V1–V28 |
| QR / CLS | [BILLING_MOMO_API.md](docs/implementation/BILLING_MOMO_API.md), [CLINICAL_RESULTS_API.md](docs/implementation/CLINICAL_RESULTS_API.md) |
| J / W / K | `backend/src/main/java/com/suncare/clinic/`, `frontend/src/`, `android/app/src/main/java/com/example/suncareclinic/` |
| CFG | `backend/pom.xml`, `backend/src/main/resources/application.properties`, `frontend/package.json`, `frontend/README.md`, `android/app/build.gradle.kts` |

Mã UC bên dưới là **mã biên soạn riêng cho tài liệu này**, không phải mã đã có trong repository. P00–P47, A00–A13, TX và AT giữ nguyên ý nghĩa nguồn.

## 1. Tổng quan, mục tiêu và phạm vi

| Nội dung | Thông tin trích xuất | Nguồn |
|---|---|---|
| Đề tài | Hệ thống quản lý phòng khám Suncare Clinic, một cơ sở ngoại trú; Web cho bệnh nhân và nhân viên, Android dùng chung API | B1, CFG |
| Mục tiêu nghiệp vụ | Liên kết đặt lịch → khám → chỉ định CLS → hóa đơn/thu tiền → thực hiện/kết quả → review/kê đơn → hoàn tất; giữ hồ sơ và chứng từ có truy vết | B1 D03–D23 |
| Mục tiêu kỹ thuật | Phân quyền theo vai trò và dữ liệu phụ trách; transaction/idempotency, chống mất cập nhật và thu trùng; snapshot nội dung lịch sử | B3–B5, J/common/config |
| Trong scope | Tài khoản, tổ chức, danh mục/giá, lịch ONSITE/LAB, đặt trực tiếp Web/Android, Encounter, CLS/ảnh, kê đơn, CASH, QR MoMo hóa đơn, avatar, lịch sử khám; báo cáo/CSV là yêu cầu còn lại | B1, P |
| Ngoài scope | Khám từ xa, slot/hold/reservation, video/LiveKit, hoàn tiền và báo cáo hoàn; nội trú, BHYT, kho/bán thuốc, giảm giá, kế toán, hóa đơn thuế | B1, G |
| Ưu tiên hiện hành | Hoàn thiện Web; tạm dừng phát triển Android. MoMo Sandbox tạm hoãn do chưa có cấu hình merchant/IPN thật | P R07.b.3.a, R03.b.1 |

### Bản đồ triển khai

| Nhóm | Hiện trạng có thể sử dụng khi viết báo cáo |
|---|---|
| Tài khoản/tổ chức/danh mục/lịch/đặt trực tiếp | Có API và Web; ledger ghi nhận các P nền và hồi quy R04–R06. Chưa chạy lại trong khảo sát |
| Khám, chẩn đoán, kê đơn, hóa đơn, CASH, CLS | Có controller/service/repository/UI và test; R02.a/b/c/d đã hoàn thành lát tái cấu trúc. Không đồng nghĩa mọi AT hoặc toàn hệ thống đã nghiệm thu |
| MoMo và QR/in hóa đơn | Có code và kiểm chứng SQL/browser với provider spy; P31/P32/P42 đang hoàn thiện, chưa xác nhận Sandbox/quét QR/IPN Internet thật |
| Avatar | API/UI Cloudinary có code; P39 đang hoàn thiện. R04.a có test provider spy, chưa đủ bằng chứng Cloudinary live |
| Ảnh/kết quả CLS | Có lưu SQL, upload/xóa DRAFT, confirm/publish/review; P40.a có bằng chứng. Quy trình đính chính sau phát hành/hoàn tất chưa hoàn thiện |
| EMR | Có lịch sử COMPLETED cùng bệnh nhân cho bác sĩ qua Encounter phụ trách; chưa có EMR bệnh nhân đầy đủ. P41 đang hoàn thiện |
| Dashboard/CSV | P43/P44 TODO; chưa thấy controller reporting trong runtime được khảo sát. Không trình bày như chức năng đã làm |
| Bộ demo/nghiệm thu/bàn giao toàn hệ thống | P45–P47 TODO; đã có test/fixture từng phần nhưng chưa phải bộ nghiệm thu toàn bộ |
| Android | Có bệnh nhân tìm/đặt/xem lịch và chức năng bác sĩ theo A07–A13; không chỉ app bệnh nhân. A13 còn IN_PROGRESS; R06.b.1 chỉ nghiệm thu phạm vi cụ thể |
| Online/video/hoàn tiền | OUT_OF_SCOPE; Web/caller và API workflow đã gỡ theo R05/R06/R07.c; schema và một số truy vấn tài chính lịch sử vẫn còn. Không ghi là đã xóa toàn bộ khỏi DB |

Nguồn: P mục R02–R07 và bảng P00–P47; A mục R06.b.1 và bảng A00–A13; kiểm tra controller dưới J/modules và import màn hình W/App.jsx.

## 2. Tác nhân, quyền và yêu cầu phi chức năng

| Tác nhân | Chức năng/quyền chính | Giới hạn dữ liệu |
|---|---|---|
| Khách chưa đăng nhập | Đăng ký bệnh nhân, đăng nhập; truy cập health | Không tự cấp tài khoản nhân viên/role |
| PATIENT | Hồ sơ bản thân, tìm/đặt trực tiếp, xem lịch của mình | Không hủy/đổi lịch trực tiếp; EMR tự xem đầy đủ là yêu cầu chưa triển khai |
| DOCTOR | Lịch được giao, tiếp nhận/khám, tiền sử/dị ứng, chẩn đoán, CLS/review, kê đơn, lập/in/chuẩn bị QR hóa đơn, hoàn tất | Đúng bác sĩ phụ trách; lịch sử bác sĩ khác chỉ qua context cùng bệnh nhân, COMPLETED và dữ liệu được công bố |
| LAB_STAFF | Lịch LAB, hàng chờ, xác nhận có mặt/tiếp nhận/bắt đầu, nháp/xác nhận/phát hành kết quả, ảnh | Đúng khoa/phòng/lịch trực/người nhận; không sửa bệnh án bác sĩ hoặc xác nhận CASH |
| DEPARTMENT_HEAD | Lập phân công và công bố lịch trong khoa được giao | Quyền bổ sung của DOCTOR; nhiệm kỳ/phân khoa hợp lệ. Không tự có quyền sửa Encounter của người khác |
| CASHIER | Tìm hóa đơn, xem/in, thu CASH, chuẩn bị QR/đối soát MoMo | Chỉ thông tin cần thu; không khám/kê đơn, không hoàn tiền, không tự xác nhận MoMo |
| SYSTEM_ADMIN | Cấp/khóa staff, gán/thu hồi role, quản lý tổ chức/phân khoa/danh mục/giá/ca | Không mặc nhiên quyền sửa bệnh án hoặc công bố lịch trưởng khoa |
| MoMo (hệ thống ngoài) | Checkout/QR, IPN, truy vấn giao dịch | Backend xác minh; redirect/ảnh QR không là chứng cứ đã thu |
| Cloudinary (hệ thống ngoài) | Lưu avatar | Không lưu ảnh CLS; tích hợp live chưa nghiệm thu |

- `STAFF` là account type, không phải role; Account gắn Patient **hoặc** Staff, không cả hai. Backend kết hợp role/permission với owner/phân công/khoa/phòng. Nguồn: B1 D01–D02, B4; `J/common/config/SecurityConfig.java` và service từng module.
- Scheduler là thành phần tự động nội bộ; có thể ghi như chủ thể SYSTEM trong activity/sequence, không nhất thiết vẽ thành tác nhân ngoài hệ thống.

| Yêu cầu phi chức năng | Cơ chế có trong thiết kế/code | Giới hạn bằng chứng |
|---|---|---|
| Xác thực/bảo mật | BCrypt; JWT HS256, Bearer8 giờ; AuthToken lưu server; kiểm tài khoản/role mỗi request; logout thu hồi token; denyAll cho route không cho phép | Không tuyên bố có MFA, refresh token, SSO hoặc pentest |
| Toàn vẹn | SQL FK/CHECK/unique; BigDecimal; transaction, khóa, CommandReceipt/idempotency, rowversion | Race phải căn cứ SQL IT thực tế, không unit test đơn thuần |
| Bảo mật hồ sơ/tệp | Phạm vi dữ liệu ở backend; ảnh y tế qua API kiểm quyền, no-store/nosniff; không URL ảnh CLS công khai | Chưa đánh giá bảo mật triển khai Internet toàn diện |
| Bất biến/truy vết | Snapshot tên/giá/liều; ResultVersion, event/audit; không ghi đè chứng từ phát hành | Audit không đồng nghĩa đã có UI audit hoặc SIEM |
| Khả dụng UI | Loading/empty/error/success, retry/409, responsive; Web tiếng Việt, Android Compose | Không có SLA hoặc số liệu usability chính thức |
| Dễ bảo trì | Module, Controller–Service–Repository, DTO tường minh; React services; Android ViewModel/Repository | Không có bằng chứng microservices/CQRS/queue phân tán |
| Hiệu năng | Index nghiệp vụ, phân trang, transaction ngắn; không giữ transaction khi gọi provider/upload/in | Chưa có benchmark tải, p95, số người dùng đồng thời được nghiệm thu |
| Thời gian/cấu hình | UTC dữ liệu, Asia/Saigon hiển thị/lọc; secret local/env, Flyway opt-in | Local SQL dùng native authentication; cấu hình dev không là thiết kế bảo mật production |

Nguồn: B3–B5; `J/modules/account/service/{AccountAuthService,JwtTokenService,PatientRegistrationService}.java`, `J/common/config/JwtAuthenticationFilter.java`; CFG.

## 3. Quy tắc nghiệp vụ cốt lõi

| ID biên soạn | Quy tắc cần giữ trong đặc tả | Nguồn |
|---|---|---|
| BR01 | Chỉ đặt trên lịch công bố, đúng chuyên khoa/ngày/ca/còn chỗ/giá hiệu lực; chọn bác sĩ hoặc tự phân tỷ lệ booked/capacity thấp nhất, hòa theo mã | B1 D03–D04; appointment service |
| BR02 | Đặt trực tiếp tạo Appointment + Encounter/event nguyên tử trước thanh toán; giữ triệu chứng PrevisitResponse; không hủy/đổi lịch trực tiếp | B1 D06/D20; TX03 |
| BR03 | Một khoa chính/staff tại một thời điểm; bác sĩ nhiều chuyên khoa; nhiều lab staff có thể cùng phòng/ca; LAB có Chủ nhật, không suy ONSITE cũng được Chủ nhật | B1 D19 và cập nhật phân lịch LAB |
| BR04 | Bắt đầu khám đúng bác sĩ, xác nhận có mặt và snapshot tiền sử/dị ứng một lần. Tiền sử nền khác danh sách lần khám cũ | B1 phần bổ sung; encounter service |
| BR05 | FINAL phải chọn DiagnosisConcept hợp lệ; PRELIMINARY cho mô tả chưa có mã. Snapshot mã/hệ/phiên bản/tên; không tự ánh xạ dữ liệu mã cũ | B1 bổ sung chẩn đoán; EncounterClinicalService |
| BR06 | Dị ứng chọn Allergen; chất chưa có cần ghi chú; không trùng cùng chất đang áp dụng. Snapshot cũ không đổi khi danh mục đổi | B1 bổ sung dị ứng |
| BR07 | Một phí khám/Encounter; giá khám chốt lúc đặt, CLS chốt lúc chỉ định; CLS mới sau invoice phát hành vào hóa đơn bổ sung | B1 D08/D11; TX07 |
| BR08 | Invoice ISSUED không đồng nghĩa đã thanh toán. Tiền phân bổ theo từng dòng; chỉ CASHIER thu CASH và thu đủ khoản hợp lệ còn lại, không tạo khoản CASH mới một phần | B1 T07, B4 cashier, TX05; CashPaymentService |
| BR09 | CLS trả đủ mới READY; lúc này chốt10 ngày/240 giờ. Chưa trả đủ chưa có deadline10 ngày; không đổi hạn lịch sử | B1 D13/T01; cash/MoMo settlement |
| BR10 | Tiếp nhận LAB xác nhận có mặt và queue nguyên tử; đúng phòng/ca; mỗi Order một queue active và một người nhận, một nhân viên có thể nhận nhiều Order | B1 P25; TX08 |
| BR11 | Qua ngày: queue cũ chưa bắt đầu → DEFERRED, Order READY; Encounter có thể WAITING_CLS. Quay lại dùng cùng Order/tiền/hạn; không thu lại/gia hạn; LAB không tự resume Encounter | B1 quyết định P26 |
| BR12 | Chỉ bác sĩ phụ trách hủy chủ động CLS chưa thu/chưa bắt đầu, trước tiếp nhận. Có bất kỳ khoản thu lịch sử thì mọi user bị chặn hủy | B1 F01; ClinicalOrderCancellationService |
| BR13 | SYSTEM tự hủy CLS khi now>=expires_at và chưa bắt đầu; START hợp lệ khi now<expires_at. Đã bắt đầu trong hạn được tiếp tục. Không hoàn tiền | B1 T01/F01; expiry service |
| BR14 | CLS đã trả hết hạn: chỉ trạng thái thực hiện thay đổi; giữ dòng hóa đơn/snapshot/charge/thực thu/phân bổ, hiển thị hết hạn/hủy | B1 F02; R02.d |
| BR15 | Kết quả DRAFT → CONFIRMED → PUBLISHED; bản phát hành bất biến. Review đúng bản hiện hành; đính chính bằng phiên bản mới là yêu cầu chưa hoàn thiện quy trình sau hoàn tất | B1 D17; P27/P28/P40 |
| BR16 | Thuốc không quản lý tồn kho/bán thuốc; kê DRAFT/ISSUED, snapshot tên/liều/đơn vị, bản phát hành bất biến; đơn không bắt buộc | B1, B3 phần đơn thuốc; prescription service |
| BR17 | Complete cần FINAL, hết phải thu, mọi CLS review bản PUBLISHED hiện hành hoặc hủy hợp lệ, không đơn DRAFT; cập nhật Appointment cùng transaction | B1 F04; EncounterClinicalService |
| BR18 | MoMo trùng không ghi tiền lần hai; tiền muộn phân bổ nếu còn điều kiện; không vượt phải thu. Thực thu thừa/không phân bổ được giữ để đối soát ngoài hệ thống; không chặn Complete khi đủ F04 | B1 F03–F04; QR; MomoSettlementService |
| BR19 | Avatar Cloudinary; ảnh CLS SQL VARBINARY(MAX), tối đa5 ảnh/kết quả,5 MiB/ảnh, JPG/JPEG/PNG; chỉ upload/xóa DRAFT | B1 D21, V25; media/clinical |
| BR20 | Không xóa lịch sử tiền/event/chứng từ, không sửa migration đã áp dụng; schema contraction phải qua gate và phương án retention | DB R07.b.1–3 |

## 4. Danh sách và đặc tả Use Case rút gọn

Quy ước: mọi UC nội bộ yêu cầu đăng nhập và quyền ở mục2; lỗi ghi nhiều bảng phải rollback. Các dòng “có code” không tự chứng nhận toàn UC đã nghiệm thu. BR ở mục3 là ràng buộc chi tiết dùng chung.

| UC / tác nhân | Tiền điều kiện, kích hoạt | Luồng chính → hậu điều kiện | Nhánh lỗi/ngoại lệ, trạng thái và nguồn |
|---|---|---|---|
| UC01 Đăng ký / Khách | Chưa có login trùng; gửi form | Validate → hash → Patient/Account/AccountRole → tài khoản PATIENT | Trùng/sai input/role tự gửi bị từ chối; rollback. Có code; P03, account/registration |
| UC02 Đăng nhập/đăng xuất / Mọi tài khoản | Account hoạt động | Kiểm mật khẩu → AuthToken/JWT → me; logout thu hồi token | Sai mật khẩu/khóa/hết hạn/role thu hồi có hiệu lực request sau. Có code; P04, account/auth |
| UC03 Hồ sơ/avatar / Người dùng, Admin staff | Đúng chủ thể/version | Xem/sửa field cho phép; upload avatar → cập nhật URL/public_id | Sai quyền/409/file/provider/DB lỗi; không xóa ảnh cũ trước commit. Avatar live chưa nghiệm thu; P06/P39/R04.a |
| UC04 Quản lý tài khoản staff / Admin | ACCOUNT_MANAGE | Tạo Staff/Account; gán/thu hồi role, khóa | Trùng login/role lệch type/trưởng khoa thiếu DOCTOR bị chặn. Có code; P07, StaffManagementService |
| UC05 Tổ chức/phân khoa / Admin | ACCOUNT_MANAGE hoặc CATALOG_MANAGE theo API | Khoa/chuyên khoa/phòng; liên kết, phân khoa/chuyên khoa/nhiệm kỳ | Chồng hiệu lực/sai loại phòng; ngừng dùng thay xóa lịch sử. Có code; P08–P10, organization |
| UC06 Danh mục/giá / Admin | CATALOG_MANAGE | Dịch vụ/phòng/giá khám-CLS, ca, thuốc, dị ứng | Giá không dương/chồng hiệu lực/liên kết sai; snapshot cũ giữ nguyên. Có code; P11–P12/P22.a, clinical/prescription/encounter |
| UC07 Lập/công bố lịch / Trưởng khoa | Đúng khoa/nhiệm kỳ; lịch DRAFT | Chọn ngày-ca → phân ONSITE/LAB → kiểm batch → publish nguyên tử | Giao lịch/sai vai trò/phòng/sức chứa/giá; lịch công bố không sửa ảnh hưởng bệnh nhân. Có code; P13–P14, TX02, scheduling |
| UC08 Tìm/đặt trực tiếp / Patient | Lịch công bố còn chỗ | Chọn chuyên khoa/ngày/ca/bác sĩ tùy chọn, triệu chứng → tự phân nếu cần → Appointment BOOKED + Encounter PLANNED | Hết chỗ/giá/lịch đổi/giành chỗ cuối; retry key trả kết quả cũ. Có Web/Android/API; P15–P16, TX03 |
| UC09 Xem lịch / Patient, Doctor, Lab | Đúng tài khoản/phân công | Lọc ngày/ca/trạng thái → danh sách/chi tiết/timetable | Không lộ lịch người khác; không đổi/hủy trực tiếp. Có code; P17, appointment/scheduling |
| UC10 Bắt đầu/khai thác bệnh sử / Doctor | Encounter PLANNED thuộc mình | Xác nhận có mặt → start → snapshot; quản lý tiền sử/dị ứng theo quyền | Sai người/trạng thái/version; không chụp lại snapshot. Có code; P18/R02.a, encounter |
| UC11 Ghi lâm sàng/chẩn đoán / Doctor | Lượt có thể ghi | Sinh hiệu/notes/triệu chứng → PRELIMINARY/FINAL từ danh mục | Input/ICD/version không hợp lệ; sai bác sĩ. Có code; P19, EncounterClinicalService |
| UC12 Chỉ định CLS / Doctor | Lượt có thể ghi, dịch vụ/giá hợp lệ | Tạo Order + InvoiceLine trong một transaction; dùng draft hoặc bổ sung | Snapshot/rollback/thu phí khám lần hai; chưa trả đủ không READY. Có code; P24/R02.b, TX07 |
| UC13 Lập/phát hành/in hóa đơn / Doctor; Cashier đọc/in | Đúng lượt, draft hợp lệ/version | Tạo phí khám nếu chưa có → xác nhận issue → snapshot → print-detail/in A4 | 409 stale/đã issue/thiếu dòng,503 cấu hình cơ sở; ISSUED chưa phải PAID. Có Web/API; P20/P42, R07.b.3.a |
| UC14 Thu CASH / Cashier | Invoice ISSUED đủ điều kiện, còn phải thu | Khóa nguồn → kiểm key/số tiền → Payment/Allocation → cập nhật READY/deadline | Thu vượt/thiếu/đua MoMo/rollback; replay tiền cũ. Có code/SQL IT; P21, TX05 |
| UC15 QR/thu MoMo / Doctor chuẩn bị, Cashier đối soát, MoMo IPN | Invoice payable; cấu hình merchant | PaymentRequest → provider ngoài transaction → lưu QR; xác minh IPN/query → Event → settlement Payment/Allocation | Sai chữ ký/trùng/timeout/muộn/thừa/không phân bổ; giữ thực thu, không refund/booking. Có code; Sandbox DEFERRED; P31–P32, QR |
| UC16 LAB tiếp nhận/bắt đầu / Lab | Order đủ tiền/còn hạn, đúng khoa/phòng/ca | Xác nhận có mặt + queue/accept → start đúng người nhận | Sai phòng/người/hết hạn/queue trùng; cạnh tranh START/expiry. Có code; P25, TX08 |
| UC17 Hoãn/quay lại / SYSTEM, Lab, Doctor | Chưa bắt đầu, còn hạn | Carryover đóng queue ngày cũ, READY/WAITING_CLS → Lab tiếp nhận lại; Doctor chủ động resume | Không gia hạn/tạo order hoặc thu tiền lần hai; job cấu hình riêng. Có code; P26, B1 |
| UC18 Hủy/hết hạn CLS / Doctor, SYSTEM | F01 hoặc tới hạn chưa start | Doctor hủy chưa thu cùng dòng phù hợp; SYSTEM expiry chỉ hủy thực hiện khi đã trả | Sai bác sĩ/đã thu/đã start bị chặn; F02 giữ tiền, retry job không lặp. Có code; R02.d, TX09 |
| UC19 Nhập/ảnh/phát hành kết quả / Lab | Order IN_PROGRESS, đúng người nhận | Nhập cấu hình LAB/IMAGING và ảnh DRAFT → CONFIRMED → PUBLISHED | Sai version/ảnh/quyền; sau phát hành bất biến. Đính chính sau hoàn tất chưa xong; P27/P40, CLS |
| UC20 Đọc/review kết quả / Doctor | Đúng Encounter; bản PUBLISHED | Đọc kết quả/ảnh → nhận xét/review đúng current version | Không review draft/bản cũ mới bị thay/sai lượt; replay bất biến. Có code; P28, CLS |
| UC21 Kê đơn / Doctor | Lượt IN_PROGRESS, thuốc active | Tạo/sửa DRAFT → validate liều/đơn vị/số lượng → ISSUED; bỏ draft khi cần | Sai owner/version/thuốc; không sửa đơn phát hành. Có Web/API; P22, prescription |
| UC22 Hoàn tất lượt khám / Doctor | FINAL và BR17 | Backend kiểm tất cả điều kiện → Encounter/Appointment COMPLETED + event | Thiếu FINAL/nợ/CLS chưa review/đơn DRAFT chặn409; không bắt buộc có đơn. Có code; R02.a/d, TX10 |
| UC23 Lịch sử khám / Doctor | Context của mình; cùng Patient, target COMPLETED | Danh sách phân trang → lâm sàng/snapshot/đơn ISSUED/kết quả PUBLISHED | Khác Patient/context/target không hợp lệ404; không draft/tệp. Có code một phần EMR; P41/R04.b, medicalrecord |
| UC24 EMR bệnh nhân / Patient | Hồ sơ của mình đã công bố | Yêu cầu đích: tổng hợp hồ sơ chỉ đọc | Chưa triển khai đầy đủ, không lấy UC23 thay thế; P41 |
| UC25 Dashboard/CSV / Theo vai trò | Phạm vi bác sĩ/khoa/thu ngân/admin | Yêu cầu đích: truy vấn tổng hợp → kiểm quyền → CSV/audit | P43/P44 TODO; chống nhân JOIN, ngày VN, BOM/quoting/formula. B6 |

- Không vẽ UC slot/giữ chỗ/video/hủy online/hoàn tiền vào sơ đồ scope đích. Nếu cần phần lịch sử chuyển scope: P30/P33–P38 OUT_OF_SCOPE, không gọi là UC hoàn thành.
- Quan hệ UML đề xuất: UC08 dùng kiểm lịch/giá/capacity; UC13 in có thể kèm UC15 chuẩn bị QR; UC14/UC15 dùng phân bổ và kiểm READY; UC19 có ảnh tùy chọn; UC22 kiểm BR17. Đây là phân tích để vẽ, chưa phải sơ đồ UML được repo phê duyệt.

## 5. Kiến trúc và công nghệ

| Lớp/thành phần | Hiện trạng xác minh | Nguồn |
|---|---|---|
| Tổng thể | Hai client Web/Android → HTTP JSON REST Spring Boot → SQL Server; MoMo/Cloudinary là adapter ngoài. Backend một ứng dụng chia module, không thấy microservices | J/modules, CFG |
| Backend | Java21; Spring Boot4.1.2; WebMVC, Security, Validation, JDBC/JdbcTemplate, Hikari qua starter, OAuth2 JOSE; Maven wrapper | backend/pom.xml |
| Tầng nghiệp vụ | Controller nhận request/validate; Service transaction/quyền/quy tắc; Repository SQL tham số hóa; DTO request/response. `common` gồm config/auth/error/health | G, J |
| Modules | account, organization, scheduling, appointment, encounter, clinical, prescription, billing, medicalrecord, media; reporting chưa có chức năng runtime theo khảo sát; video đã gỡ workflow | J, P R07.c.1 |
| Web | React JavaScript19.3.1, Vite8.3.5, Tailwind4.3.3 theo khai báo package; Font Awesome, lucide-react, qrcode. Hooks/fetch/services, lazy/Suspense ở App; không Redux/TypeScript | frontend/package.json, W/App.jsx |
| Android | Kotlin, Compose/Material3, ViewModel/Repository, Retrofit/Gson/OkHttp; minSDK26, target36, compile36.1; module compile Java11 | android/app/build.gradle.kts, K |
| Auth client | Web token ở sessionStorage; Android có TokenStorage/AuthInterceptor. Không gọi đây là session cookie hoặc offline EMR | W/services/accountApi.js, A A02 |
| Database | SQL Server, migration Flyway V1–V28; money decimal(19,0), Unicode nvarchar, UTC datetime2(3), rowversion | DB, B3 |
| Tệp | Avatar Cloudinary REST; ảnh CLS byte SQL FileObject/ResultAttachment | B1, V25, media/clinical |
| Local deployment | Vite5173 proxy `/api` đến8080; Android API localhost8080 qua adb reverse. Harness thử dùng8081/5178. Backend mặc định DB SuncareClinic/native auth, Flyway=false/sql.init=never, expiry opt-in false | CFG, frontend/vite.config.js, P/A |
| Kiểm thử | JUnit/Spring Boot/MockMvc, Mockito provider spy; SQL IT explicit; browser Node/Playwright/Edge; Android unit/Compose instrumentation/Gradle lint | P, A, backend/src/test, frontend/tests |

Phiên bản trên là phiên bản **khai báo source**, không xác nhận phiên bản thực tế đã deploy; chưa kiểm toàn dependency lock/transitive hoặc môi trường production.

## 6. Database: bảng, quan hệ, ràng buộc

### 6.1. Schema vật lý hiện có trong migration

| Nhóm | Bảng nghiệp vụ có CREATE TABLE trong V1–V28 | Vai trò / trạng thái |
|---|---|---|
| Tài khoản/tổ chức | Patient, Staff, Account, Role, Permission, AccountRole, RolePermission, Department, Specialty, DepartmentSpecialty, StaffDepartment, StaffSpecialty, DepartmentHeadAssignment, Room | Hồ sơ, tài khoản/quyền và cơ cấu; giữ |
| Danh mục/lịch | Service, RoomService, ServicePrice, ShiftDefinition, WorkSchedule, WorkAssignment | Giá, phòng hỗ trợ, lịch DRAFT/PUBLISHED; giữ ONSITE/LAB |
| Vận hành/tệp | FileObject, SystemSetting, CommandReceipt, AuditEvent, AuthToken | Tệp/setting/idempotency/audit/thu hồi token; giữ phần cần thiết |
| Lịch hẹn | Appointment, AppointmentEvent | Đích chỉ nguồn trực tiếp; cột/FK online còn trong schema |
| Khám/bệnh sử | Encounter, PatientHistory, PatientAllergy, EncounterHistorySnapshot, VitalSign, PrevisitResponse, Diagnosis, EncounterEvent, Allergen, DiagnosisConcept, Symptom, EncounterSymptom | Giữ; PrevisitResponse dùng triệu chứng đặt trực tiếp, không phải bảng bỏ toàn bộ |
| CLS | ClinicalOrder, ClinicalQueueEntry, ClinicalOrderEvent, ResultVersion, ServiceAnalyte, ResultValue, ResultAttachment, ClinicalReview | Chỉ định, queue, cấu hình chỉ số, kết quả/ảnh/review; giữ |
| Thuốc | Drug, Prescription, PrescriptionItem | Danh mục/kê đơn; không kho/bán thuốc |
| Thu tiền | Invoice, InvoiceLine, PaymentRequest, PaymentEvent, Payment, PaymentAllocation | Chứng từ, QR, sự kiện xác minh, thực thu, phân bổ; giữ |
| Legacy OUT_OF_SCOPE | OnlineSlot, BookingHold, SlotReservation, VideoSession, VideoParticipation, RefundRequest, Refund |7 bảng vẫn có DDL lịch sử, chưa DROP; không còn là workflow đích |

- P R07.b.3.a ghi DB thử V28,63 bảng nghiệp vụ + Flyway history; nguồn CREATE TABLE phù hợp63 bảng. Đây là bằng chứng repository/ledger, **không phải kiểm DB live ở lượt này**.
- V1–V11 nền; V12 nullable granted_by/seed quyền; V13 AuthToken; V14–V16 lịch/tổ chức lịch sử; V17 Allergen; V18 DiagnosisConcept; V19–V20 hỏi bệnh/triệu chứng; V21–V23 thuốc/đơn vị; V24 kiểu chỉ số; V25 ảnh SQL; V26 video participation legacy; V27 qr_code_data; V28 symptom_progression legacy.
- Chưa thấy V29 trong danh sách migration khảo sát. Đích56 bảng (=63−7) là **đề xuất có điều kiện**, chưa là schema đã áp dụng. Không sửa/xóa migration lịch sử.

### 6.2. Quan hệ chính để vẽ ERD

| Quan hệ | Cardinality / lưu ý |
|---|---|
| Patient/Staff ↔ Account | Mỗi hồ sơ tối đa một account tương ứng qua filtered unique; mỗi Account đúng một Patient hoặc Staff, CHECK theo type |
| Account ↔ Role ↔ Permission | N–N qua AccountRole và RolePermission; granted_by nullable cho tự đăng ký/bootstrap |
| Department ↔ Specialty; Staff ↔ Department/Specialty | N–N có bảng nối; StaffDepartment và trưởng khoa có thời hạn, kiểm chồng hiệu lực ở service/transaction |
| WorkSchedule → WorkAssignment |1–N; assignment gắn staff/room/shift/work_date, specialty/capacity theo ONSITE hoặc LAB |
| Patient/Staff/WorkAssignment → Appointment → Encounter | Bệnh nhân/bác sĩ có nhiều appointment; trực tiếp tạo1 Encounter cho mỗi appointment trong nghiệp vụ. Appointment chứa snapshot giá đặt |
| Patient → PatientHistory/PatientAllergy; Encounter → snapshot/vitals/diagnoses/symptoms | Nhiều record; snapshot cố định tại start, lịch sử nền không bị thay bởi review lần khám cũ |
| Encounter → ClinicalOrder → QueueEntry/ResultVersion |1–N; queue active có ràng buộc riêng. Nhiều version/Order, current PUBLISHED dùng để review |
| ResultVersion → ResultValue/ResultAttachment/ClinicalReview | Kết quả chứa chỉ số và liên kết FileObject; review tham chiếu đúng version. Xem FK cụ thể V7/V25 khi vẽ chi tiết |
| Encounter → Prescription → PrescriptionItem → Drug |1–N,1–N, mỗi item tham chiếu Drug và giữ snapshot liều/tên/đơn vị |
| Encounter → Invoice → InvoiceLine |1–N invoice gồm đầu/bổ sung; line EXAMINATION/CLS; Order liên kết dòng thu, một phí khám hoạt động mỗi lượt là quy tắc xuyên invoice |
| Invoice → PaymentRequest/Event/Payment; Payment ↔ InvoiceLine | Nhiều request/event/payment; N–N tiền–dòng qua PaymentAllocation; Event có thể chưa có Payment, Payment có thể còn tiền chưa phân bổ |

Nguồn: B2/B3, V1–V9/V13/V17–V19/V25. Cardinality nghiệp vụ không luôn đồng nghĩa DB bắt buộc tồn tại hai chiều: ví dụ không tự suy FK đảm bảo mọi Invoice đã có line.

### 6.3. Ràng buộc và điểm schema cần phân biệt

- PK bigint/identity hoặc khóa ghép bảng nối; FK giữ định danh; code/login unique; danh mục ngừng dùng thay hard delete; chứng từ không cascade-delete tùy tiện. Tiền BigDecimal/decimal, không float; số lượng/số đo có precision riêng. [B3, SQL V1–V9]
- SQL CHECK miền trạng thái, tiền/số lượng, nguồn Account/Appointment/Invoice; unique provider transaction/idempotency và index hỗ trợ tìm lịch/queue/thanh toán. Chống giao khoảng lịch/giá, đủ tiền, hoàn tất là quy tắc transaction, không chỉ CHECK. [B5, V11–V13, repository]
- Khóa UPDLOCK/HOLDLOCK, applock theo command/tài nguyên; thứ tự logic lịch/assignment → Appointment/Encounter → Order → Invoice/line → Payment/Allocation; rowversion chống cập nhật mất dữ liệu. [B5, các repository]
- Runtime R07.b.2 không đọc Invoice.hold_id; schema vẫn có hold_id/online_slot_id/FK/check/enum cũ. PrevisitResponse.symptoms giữ; symptom_progression chỉ được bỏ sau gate không có nội dung. [DB R07.b.1–2]
- Refund/RefundRequest còn được một số query dùng để tính net lịch sử. Không được thay bằng0 hoặc DROP trước khi chứng minh dữ liệu/gói chuyển đổi đồng bộ; Payment thực thu và Allocation phải giữ. [DB, P R07.c.2/R07.b.1]
- Gate chỉ đọc `docs/database/ONSITE_CONTRACTION_PREFLIGHT.sql`: manifest V28,14 BLOCK/9 KEEP; dữ liệu legacy khác0 phải dừng; không tự xóa/chuyển nguồn/đóng nghĩa vụ. Backup/restore/writer shutdown/ủy quyền apply là điều kiện khác. [DB R07.b.3]
- Không thấy CREATE VIEW trong chuỗi migration qua tìm kiếm có chọn lọc; chưa khảo sát SQL module/trigger phát sinh ngoài source hoặc metadata DB live. Không khẳng định DB không có trigger/view.

## 7. API và giao diện

| Nhóm | Endpoint tiêu biểu có controller hiện tại | Giao diện / giới hạn |
|---|---|---|
| Auth/account | POST `/api/accounts/register`, `/api/auth/login`, `/api/auth/logout`; GET `/api/auth/me`; GET/PUT `/api/accounts/profile`; POST avatar | AccountForm, PersonalProfile, StaffManagement; Android auth/profile |
| Admin | `/api/admin/staff`, `/staff-assignments`, `/organization`, `/services`, `/drugs`, `/allergens`, `/scheduling/shifts` | Quản lý khoa/chuyên khoa/phòng, phân công, danh mục/giá/ca; quyền khác nhau theo API |
| Scheduling | `/api/head/schedules`, `/{scheduleId}/assignments`, POST `/{scheduleId}/publish` | DepartmentScheduleManagement/calendar; lịch công bố, ONSITE/LAB |
| Booking | GET `/api/appointments/onsite/options`, `/availability`; POST `/bookings` | OnsiteAppointmentSearch; Android OnsiteSearch/booking |
| Lịch cá nhân | `/api/patient/appointments`, `/api/doctor/appointments`, doctor `/timetable` | AppointmentSchedule/DoctorTimetable, Android lịch bệnh nhân/bác sĩ |
| Khám | `/api/doctor/encounters`, `/{id}/start`, `/complete`, `/histories`, `/allergies`; `/clinical/notes`, `/vitals`, `/diagnoses`; `/api/doctor/diagnosis-concepts` | DoctorEncounters: worklist và chi tiết lâm sàng, thuốc/CLS/viện phí |
| Chỉ định/review | `/api/doctor/encounters/{id}/clinical-orders`, `/options`, `/{orderId}/cancellation`, `/cancel`; `/clinical-results/{resultId}/review` | EncounterClinicalOrders, ClinicalOrderCancellation; không refundRequests |
| Lab | `/api/lab/assignments`, `/orders`, `/counts`, `/history`; orders `/{id}/accept`, `/start`, `/result-config`, `/result/draft`; results `/confirm`, `/publish`, `/attachments` | LabTimetable/LabWorkspace; hàng chờ/chưa thực hiện, form LAB/IMAGING/ảnh/lịch sử |
| Thuốc | `/api/doctor/drugs`; `/api/doctor/encounters/{id}/prescriptions`, `/{prescriptionId}/issue`, DELETE draft | UI đơn thuốc trong khám; Android hiện có xem đơn, không suy có đầy đủ tạo/sửa |
| Invoice | `/api/doctor/encounters/{id}/invoices`, `/{invoiceId}/issue`, `/print-detail`, `/momo-checkout`; `/billing-summary` | EncounterInvoices/InvoiceDetailModal/InvoiceContent; in A4/QR khi đủ điều kiện |
| Cashier/MoMo | `/api/cashier/invoices/search`, `/{id}/detail`, `/cash-payments`, `/print-detail`, `/momo-checkout`, `/momo-reconciliation`; POST `/api/payments/momo/ipn` | CashierPayments/CashierMomoCheckout; không nút xác nhận MoMo giả, không workflow hoàn |
| Lịch sử | `/api/doctor/encounters/{contextId}/history`, `/{previousEncounterId}` | Lịch sử chỉ đọc qua context; chưa thấy API EMR bệnh nhân đầy đủ |
| Health | GET `/api/health`, `/actuator/health` | Tín hiệu kết nối, không đại diện toàn nghiệp vụ hoạt động |

- Nguồn API: annotations của `J/modules/*/controller/*Controller.java`; QR/CLS có hợp đồng riêng. URL trong bảng là **nhóm/tiêu biểu**, không phải OpenAPI toàn bộ; biến `{id}` viết ngắn theo nhóm, không ghép chéo ID của tài nguyên khác.
- REST JSON; multipart avatar/ảnh; API bytes ảnh theo quyền. Error chung `code`, `message`, `fieldErrors`;401 xác thực,403 quyền,404 không thấy/không thuộc phạm vi,409 xung đột/trạng thái/version/key,400 validation,503 cấu hình/provider theo adapter. [J/common/response/ApiError.java, exception handler, QR]
- Command cần `Idempotency-Key` theo endpoint; update cần version base64 rowversion. Server tự quyết định status/giá/quyền, không tin dữ liệu client. Không mọi POST đều có cùng hợp đồng key/version. [DTO/service, B5]
- Web điều hướng theo quyền trong App với lazy component; không tự coi tên màn hình là URL SPA độc lập. Token sessionStorage, gọi API trong services; UI cần tải/rỗng/lỗi/thành công và xử lý phiên hết hạn. [W/App.jsx, W/services]

## 8. Luồng xử lý chính để dựng sequence/activity

| Luồng | Thứ tự thành phần/thao tác | Điểm cần thể hiện |
|---|---|---|
| Đăng ký | UI → RegistrationController → Service → Repository → Patient/Account/Role | Một transaction, BCrypt, login trùng/rollback |
| Xác thực | Request Bearer → JwtAuthenticationFilter → AccountAuthService/DB token/account/roles → controller | JWT hợp lệ chưa đủ nếu tài khoản/token/quyền đã bị thu hồi |
| Đặt trực tiếp | UI options/availability → booking command → khóa lịch/assignment → kiểm/auto-assign → Appointment/Encounter/Previsit/event/receipt | Retry và cạnh tranh chỗ cuối; giá snapshot; không MoMo/hold |
| Khám → lập phí | Doctor worklist → start/snapshot → clinical/FINAL → tạo invoice/line → issue/version/snapshot → print-detail | Phân quyền owner, phí khám duy nhất; issue khác payment |
| CASH | Cashier tìm invoice → collect → khóa nguồn/Order/Invoice/command → Payment/Allocation → kiểm mỗi CLS trả đủ → READY/deadline | Số tiền thu đủ số dư; rollback đồng bộ, CASH–MoMo race |
| MoMo | Checkout chuẩn bị request → thả transaction/gọi provider → khóa kiểm lại/publish QR → IPN/query xác minh → Event commit → settlement transaction → Payment/Allocation/READY | alt chữ ký sai/trùng/muộn/thừa/CASH xen vào; tiền chưa phân bổ không bị xóa; Event giữ để retry settlement lỗi |
| LAB | Order đủ tiền → lab xác nhận có mặt/accept → queue → start → nháp chỉ số/ảnh → confirm → publish | Khoa/phòng/ca/người nhận; deadline kiểm dưới khóa; snapshot/version bất biến |
| Carryover/expiry | Job chọn ứng viên → transaction từng Order → kiểm lại status/hạn/started_at → defer hoặc cancel → event/audit | Không thu lại/gia hạn/refund; đua START/expiry; cấu hình bật job riêng |
| Review/complete | Doctor đọc current PUBLISHED → review → kê đơn tùy chọn → complete checks → Encounter/Appointment/event | alt thiếu FINAL/nợ/CLS chưa review/draft; CLS hủy hợp lệ và tiền thừa theo F04 |
| Lịch sử | Context Encounter của bác sĩ → cùng Patient → chỉ COMPLETED → chọn dữ liệu ISSUED/PUBLISHED | Không dùng context mở quyền sửa lượt khác; không EMR bệnh nhân đầy đủ |

Nguồn: B1 luồng chuẩn; B5 TX01/02/03/05/07/08/09/10; các service tương ứng trong J. Không vẽ TX04/TX06/TX11 online/refund như luồng còn vận hành.

## 9. Dữ liệu đầu vào để vẽ UML/ERD

| Sơ đồ | Thành phần cần lấy | Điểm tránh mô tả sai |
|---|---|---|
| Use Case | Actor mục2 + UC01–UC25; đánh dấu UC24/25 planned, UC15 chưa nghiệm thu provider | Admin không kế thừa quyền lâm sàng; MoMo xác minh tiền, bác sĩ không thu CASH |
| Component/package | Web/Android → backend modules → SQL Server; MoMo/Cloudinary qua adapter; scheduler nội bộ | Không dựng message broker, microservices hoặc kho EMR sao chép |
| Deployment | Browser/Vite development, Android emulator/device, Spring JVM, SQL Server; external HTTPS providers | Production HTTPS/domain/topology chưa chốt; localhost dev không mô tả thành deployment Internet |
| Class/domain | Nhóm entity/tables ở6.1, quan hệ6.2; service/controller/repository/DTO là lớp triển khai | Backend JDBC, không vẽ thành hệ thống JPA entity/Hibernate |
| Sequence |10 luồng mục8; lifeline UI → API → service → repository → DB/provider; alt/transaction theo cột cuối | Không giữ transaction qua upload/provider/in; không coi redirect là paid |
| Activity | Đặt lịch và chuỗi khám–thu–LAB–review–complete; nhánh không CLS/không đơn; hủy/expiry/carryover | Chưa trả đủ không vào thực hiện; expiry không thay đổi tiền đã trả |
| ERD | ERD đích:56 bảng dự kiến có điều kiện; ERD vật lý V28:63 bảng + history; xem FK SQL/B2/B3 | Gắn nhãn rõ từng phiên bản; không vẽ7 bảng legacy thành nghiệp vụ đích hoặc giả đã DROP |
| State machine | Bảng dưới, đối chiếu B4 và service theo thao tác | Trạng thái lịch sử trong CHECK không đồng nghĩa có API chuyển trạng thái hiện hành |

| Đối tượng | Chuỗi trạng thái/chuyển quan trọng |
|---|---|
| WorkSchedule | DRAFT → PUBLISHED; quyền trưởng khoa, chống giao lịch |
| Appointment | BOOKED → COMPLETED cùng Encounter; CANCELLED/NO_SHOW có schema/lịch sử nhưng hủy trực tiếp không cho phép, no-show trực tiếp chưa chốt |
| Encounter | PLANNED → IN_PROGRESS → WAITING_CLS → IN_PROGRESS → COMPLETED; start chụp snapshot, complete có guard |
| ClinicalOrder | PENDING_PAYMENT → READY → IN_PROGRESS → COMPLETED; CANCELLED theo F01/expiry; queue riêng mô tả tiếp nhận |
| ClinicalQueueEntry | WAITING/ACCEPTED → STARTED → DONE; queue chưa bắt đầu qua ngày có thể DEFERRED rồi mở lượt mới |
| ResultVersion | DRAFT → CONFIRMED → PUBLISHED; review gắn version, không ghi đè bản phát hành |
| Prescription | DRAFT → ISSUED; chỉ draft có thao tác sửa/bỏ theo API |
| Invoice | DRAFT → ISSUED; VOID còn được xử lý trong read model/schema. PAID/PARTIAL/UNPAID/NOT_DUE/NOT_APPLICABLE là trạng thái tính để hiển thị, không phải enum thay Invoice.status |
| PaymentEvent/Request | Event RECEIVED/REVIEW → APPLIED khi settlement phù hợp; Request có vòng đời riêng, không đồng nhất với invoice thanh toán đủ. QR READY/MISSING/EXPIRED/STALE/PAID/NOT_PAYABLE là hướng dẫn hiển thị |

## 10. Kiểm thử, giới hạn, mâu thuẫn và phần còn thiếu

### 10.1. Bằng chứng đã ghi nhận, không chạy lại trong khảo sát

| Nhóm | Kết quả nguồn | Phạm vi kết luận được phép |
|---|---|---|
| Backend gần nhất | P R07.b.3.a: package exit0,29 default +8 preflight +6 invoice SQL IT đạt;7 kiểm tra phát hành độc lập/rollback và1 browser đã chạy riêng | Chỉ tập test chỉ định, không coverage hoặc tổng AT đạt |
| Web hóa đơn | R07.b.3.a: tạo/issue/in với API/SQL thử thật,320/375/768/1280, PDF A4; lint/build đạt | Không máy in vật lý, không Sandbox; provider chưa gọi trong kịch bản này |
| Tái cấu trúc tiền/CLS | P R02/R03/R07: kiểm SQL transaction/rollback/permission/retry, tiền đủ/thiếu/thừa/muộn, race CASH–MoMo và START–expiry theo từng lượt | Dữ liệu giả, provider spy/event giả không thay giao dịch MoMo thật |
| Ảnh/lịch sử | P R04.b và P40.a: kiểm quyền/version/giới hạn ảnh/snapshot/lịch sử | Không chứng nhận EMR bệnh nhân đầy đủ hoặc đính chính sau hoàn tất |
| Android gần nhất | A R06.b.1:8 unit, assembleDebug/lint đạt; lint0 lỗi/24 cảnh báo;1 instrumentation API thật và component,2 Compose test của lượt R06.b | Không nghiệm thu toàn navigation/form bằng tay, mọi thiết bị/mọi A04–A13; không Android checkout/CASH |
| Database | P R07.a.1: backup/rehearsal/nâng DB thử V28; R07.b.3.a hash/count63 bảng +28 history trước/sau khớp, gate CLEAR | Kết quả lịch sử trên DB thử; không xác nhận hiện trạng DB chính hoặc cho phép contraction |
| AT/TX | B6 giữ AT01–AT49; B5 TX nghiệp vụ, có mục OUT_OF_SCOPE | Checklist là yêu cầu, không tự công bố49/49 PASS; số test các phiên chồng nhau không được cộng thành tổng coverage |

### 10.2. Chưa xác minh / chưa đủ đầu vào cho báo cáo cuối

- DB live hiện tại, DB chính, metadata/constraint trusted/index/trigger ngoài source, dữ liệu lịch sử và mức tải thực tế: chưa truy vấn ở lượt này. DB thử V28/63 bảng là mốc P, không kết quả đo mới.
- MoMo merchant/IPN HTTPS/Sandbox, quét QR và tiền thật; Cloudinary live: thiếu bằng chứng nghiệm thu. Không gửi secret hoặc đưa tài khoản demo/mật khẩu vào báo cáo.
- EMR bệnh nhân đầy đủ; dashboard/CSV; bộ demo/nghiệm thu liên vai trò toàn hệ thống; deployment Internet: chưa hoàn thành hoặc chưa có bằng chứng. Không đủ dữ liệu để ghi tỷ lệ hoàn thành tổng thể.
- No-show trực tiếp và quy trình đính chính kết quả sau hoàn tất: còn quyết định/phạm vi cần chốt. Không tự mở lại no-show online hoặc workflow hoàn tiền.
- Nonfunctional: chưa có KPI tải/thời gian đáp ứng/SLA, đánh giá usability, security audit, disaster recovery production. Không bịa số người dùng, dung lượng hồ sơ hoặc tốc độ xử lý.
- Android A13 đang triển khai; scope app có bác sĩ nhưng không toàn bộ chức năng Web/Lab/Cashier. R06.b.1 không đủ để viết “Android đầy đủ chức năng”.
- Chưa kiểm toàn dependency resolved/lockfile, DTO mọi endpoint, mọi nhánh quyền và mọi migration bằng DB thật; mục API/UC là trích xuất để viết đặc tả, không thay bản OpenAPI nghiệm thu.
- Thông tin danh mục ICD-10 và căn cứ văn bản chỉ được trích theo B1; chưa kiểm chứng pháp lý hoặc nguồn ngoài repository trong lượt này. Không dùng bản khảo sát làm khẳng định tuân thủ y khoa/pháp luật.
- Thông tin báo cáo học thuật ngoài repo chưa có: tên trường/ngành, sinh viên/giảng viên, thời gian thực hiện, bài toán khảo sát thực tế/người phỏng vấn, biểu mẫu/quy chuẩn trình bày, số liệu vận hành cơ sở và đánh giá người dùng.

### 10.3. Mâu thuẫn tài liệu cần xử lý khi biên soạn

| Nguồn cũ | Cách dùng thông tin hiện tại |
|---|---|
| AGENTS P29 và đoạn phụ thuộc còn “InvoiceLine đã trả chờ quyết định” | F02 B1 đã chốt giữ nguyên dòng/tiền/phân bổ; runtime R02.d là nguồn đối chiếu. Không ghi còn chờ quyết định F02 |
| AGENTS P21 “test thu một phần” | CASH mới thu đủ số dư hợp lệ; phần thu một phần là lịch sử/hồi quy, theo B1 T07/B4/TX05 và CashPaymentService |
| B4 còn dòng no-show trực tiếp và quyền refund cũ bên cạnh OUT_OF_SCOPE | Không coi là API hiện có: controller no-show/refund đã bị gỡ; scope đích và code hiện tại ưu tiên cho mô tả triển khai |
| B1 D21 từng ghi avatar chưa triển khai trong P40.a; B3/B4 có ghi chú quyền ảnh P40.a ban đầu | Phân biệt thời điểm/phạm vi: avatar hiện có code riêng P39; doctor đọc ảnh kết quả đã có API review/P28 và hồi quy R04.b |
| SC01/R00/PROJECT_STATE cũ: giữ hoàn, DB V25, LiveKit/online | Chỉ dẫn lịch sử; thay bằng R01 và code/R07 mới. Không dùng để viết scope đích hoặc trạng thái DB hiện hành |
| SCHEMA_PLAN R07.b.1 liệt kê caller hold còn tồn tại | Mục R07.b.2 mới hơn và runtime đã bỏ Invoice.hold_id; vẫn chưa DROP cột. Bảng phụ thuộc cũ là snapshot |
| Bảng tiến độ P cũ IN_PROGRESS nhưng R02/R04/R05/R06 có lát DONE mới | Ghi theo phạm vi cụ thể và bằng chứng mới; không tự đổi toàn P thành DONE hoặc bỏ phần chưa nghiệm thu |
| Hướng dẫn kết nối58/61 bảng và snapshot63 bảng | ConnectivityIT vẫn assertion61; ledger ghi63 nghiệp vụ/V28. Không dùng assertion cũ làm số bảng thực tế, không chạy/sửa test để khớp báo cáo |
| Skill frontend/mobile tham chiếu trong AGENTS con | Skill local được tham chiếu chưa có theo các phiên trước/kiểm tra frontend; không coi đã áp dụng skill hoặc hoàn thiện design audit |

### 10.4. Hướng phát triển phù hợp scope

- Ngắn hạn: nghiệm thu Web đặt trực tiếp → bác sĩ tiếp nhận với API thật (R08.web.a); hoàn thiện các luồng còn lỗi, quyền và responsive; tiếp tục luồng CASH đầu-cuối.
- Tích hợp: khi có cấu hình hợp lệ, nghiệm thu MoMo Sandbox/QR/IPN thực và Cloudinary live; không dùng mock để đóng các mục này.
- Hồ sơ/báo cáo: EMR bệnh nhân theo quyền, hoàn thiện đính chính sau chốt nghiệp vụ, dashboard/CSV đúng phạm vi và số liệu không nhân JOIN.
- Repository/database: gói chuyển đổi SQL/caller/test đồng bộ và migration tiến có gate, retention/backup/restore theo môi trường; không DROP dữ liệu cũ để đạt schema nhỏ.
- Chất lượng/bàn giao: hoàn thiện AT còn thiếu, demo liên vai trò, tài liệu cài/chạy/bảo vệ, benchmark và đánh giá bảo mật trước deployment Internet; Android tiếp tục sau ưu tiên Web.
- Khám từ xa, hoàn tiền, nội trú/BHYT/kho thuốc không tự đưa vào hướng phát triển đã cam kết; muốn bổ sung phải có quyết định scope mới.

---

Tệp này là tư liệu trích xuất phục vụ viết báo cáo, không là báo cáo đồ án hoàn chỉnh hoặc sổ tiến độ mới. Chỉ tạo `REPORT_CONTEXT.md`; không sửa code/cấu hình/migration/tài liệu gốc, không chạy kiểm thử hoặc tác động database.
