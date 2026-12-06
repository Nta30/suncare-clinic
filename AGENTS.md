# Repository Guidelines

> **Cập nhật quên mật khẩu, 2026-12-07:** Theo yêu cầu mới, chỉ cần tên đăng nhập để gửi OTP tới email hồ sơ; hiển thị tối đa4 ký tự đầu + *** + domain, không trả email đầy đủ. UI6 ô OTP, xác minh đúng qua endpoint riêng rồi mới nhập mật khẩu mới/xác nhận. Backend đổi OTP thành token đặt mật khẩu ngẫu nhiên256bit một lần, giữ hạn ban đầu, kiểm lại quyền/email/version lúc lưu. Không nới quyền SYSTEM_ADMIN, không đổi email theo client. Đây thay input username+email của phiên bản trước; phản hồi chung/destination giả áp dụng cho tài khoản không đủ điều kiện nhưng phần email được che là thông tin gợi ý được phép hiển thị theo quyết định mới.

> **Quyết định quên mật khẩu, 2026-12-07:** Chủ dự án cho phép Patient và Staff tự khôi phục qua email đã lưu, trừ mọi tài khoản có role SYSTEM_ADMIN. Admin không nhận OTP hoặc tự reset qua endpoint công khai; kiểm lại loại trừ ở cả lúc yêu cầu và thực hiện reset. Giữ tài khoản LOCKED, chính sách mật khẩu, chống lạm dụng, OTP một lần có hạn và thu hồi phiên sau reset. Đây là thay đổi phạm vi so với đề xuất Patient-only trước đó. SMTP và migration mới phải được cấu hình có chủ đích; không tự gửi mail hoặc áp dụng DB chính trong lượt chỉ code.

> **Quyết định ảnh CLS, 2026-12-07:** Chủ dự án yêu cầu đồng bộ lưu ảnh mới trên Cloudinary. Ảnh CLS mới dùng delivery type authenticated, không URL công khai; LAB/bác sĩ/bệnh nhân đọc qua API bytes có kiểm quyền. Giữ JPG/JPEG/PNG,5 MiB/ảnh,5 ảnh/kết quả, chỉ thêm/xóa DRAFT và version/idempotency. Giữ đọc ảnh SQL cũ, không tự di chuyển/xóa dữ liệu cũ hoặc sửa migration V25. Mô tả SQL-only bên dưới là lịch sử và được thay bởi quyết định này. Gọi provider ngoài transaction SQL; giữ dấu vết bền vững để đối soát upload/xóa chưa xác minh. Yêu cầu hiện hành của chủ dự án: không chạy kiểm thử/ghi dữ liệu giả vào DB chính.

> **Quyết định SePay, 2026-12-06:** Chủ dự án yêu cầu VietQR + SePay cho hóa đơn ONSITE và xác nhận đổi nhánh này thành tự xếp queue sau trả đủ, không chờ xác nhận có mặt. SePay phân bổ đủ từng dòng CLS → READY; chỉ khi hết khoản phải thu của Encounter và còn hạn/đúng phòng hỗ trợ mới SYSTEM tạo WAITING queue, Order → QUEUED, chưa gán nhân viên. LAB tiếp nhận/bắt đầu vẫn phải đúng ca/phòng/quyền và kiểm lại tiền/hạn/version; không giả actor check-in hoặc xác nhận bệnh nhân có mặt. Quy tắc chọn phòng đã được chủ dự án xác nhận: ưu tiên requested room hợp lệ, sau đó phòng LAB active đúng khoa hỗ trợ dịch vụ theo mã phòng/id; không có phòng giữ READY và cảnh báo, không chặn lưu thực thu. CASH/MoMo giữ nhánh tiếp nhận hiện hữu. Thực thu thừa/sai nội dung giữ Payment/Event để đối soát ngoài hệ thống, không tạo hoàn tiền. TEST và LIVE tách endpoint/prefix/secret/database; chưa được phép bật/ghi DB chính trong task kiểm thử.

> **Quyết định đặt khám cùng ngày, 2026-12-06:** Bệnh nhân được đặt ca ONSITE hôm nay trước khi chính ca đó kết thúc, kể cả ca đã bắt đầu. Điều kiện thời gian: now UTC < WorkAssignment.ends_at; đúng thời điểm kết thúc trở đi không tìm/đặt được. Ca sáng hết giờ không được đặt dù ca chiều còn mở. Ngày quá khứ vẫn bị chặn; giữ lịch công bố/ACTIVE, quyền, chuyên khoa/phòng/giá/sức chứa/chống trùng. Backend lọc lúc tìm, chọn ứng viên và kiểm lại tại INSERT; replay booking đã commit giữ nguyên kết quả, không tạo booking mới sau hạn. Không đổi giờ ca hoặc dữ liệu lịch đã công bố.


> **Quyết định hiện hành 2026-12-05 — thay thế G1/G3 về giới hạn phòng:** Chủ dự án xác nhận CONSULTATION và LAB đều không giới hạn số nhân viên đồng thời; cho phép nhiều bác sĩ cùng phòng, cùng ca. Không yêu cầu cấu hình X, không kiểm đầy phòng hoặc giảm X khi phân lịch/công bố/điều chỉnh. Các mô tả X/CONSULTATION chỉ một bác sĩ bên dưới là chính sách cũ, không còn áp dụng. Vẫn chặn một nhân viên có phân công giao giờ; giữ quyền/nhiệm kỳ/phân khoa/chuyên khoa/phòng/ca/giá, G2, phụ thuộc, audit/version/idempotency và sức chứa bệnh nhân riêng theo từng assignment. Chung phòng không chia sẻ quyền bệnh án/CLS. Cột Room.max_concurrent_staff và CHECK V29 giữ nguyên như dữ liệu lịch sử, không dùng cho nghiệp vụ mới; API maxConcurrentStaff giữ tương thích nhưng không ghi cấu hình, phòng mới để NULL. Không sửa migration cũ hoặc tự thay dữ liệu phòng.


## Phạm vi hiện hành — R01, 2026-12-04

- P14.b, quyết định 2026-12-05: hợp đồng phân lịch đích tại `docs/implementation/STAFF_SCHEDULING_CONTRACT.md`. DRAFT CRUD/bỏ đợt → CANCELLED giữ lịch sử; công bố và điều chỉnh PUBLISHED không phụ thuộc được cho quá khứ/hiện tại/tương lai, không khóa chỉ vì ca đã bắt đầu/kết thúc; cảnh báo/xác nhận và audit bắt buộc. Quyền/nhiệm kỳ/phân khoa/giá/xung đột vẫn kiểm. X riêng từng phòng, CONSULTATION chỉ1 bác sĩ đồng thời, LAB nhiều staff theo X; không tự điền X phòng cũ/hủy lịch; chặn giảm X gây vượt sức chứa phần tương lai đã công bố. CRUD nháp/phân công P1, chưa code/migration, không TEST mode. Giới hạn thời gian P14.a cũ được thay bằng G2 mới; kết thúc chỉ là nhãn thời gian.

- Quyết định 2026-12-05: ONSITE và LAB hỗ trợ cả thứ Bảy và Chủ nhật; phân lịch cho quá khứ/hiện tại/tương lai theo P14.b, vẫn kiểm quyền, giá, sức chứa, phòng/ca và xung đột. Không đồng nghĩa cho bệnh nhân đặt quá khứ hoặc LAB accept/start ngoài ca thực tế. Các mô tả cũ chỉ thứ Hai–thứ Bảy không còn là chính sách đích.

- Chỉ khám trực tiếp; giữ đặt lịch Web/Android, lịch ONSITE/LAB, CASH và MoMo chỉ qua QR trên hóa đơn in cho phí khám/CLS; giữ account/quyền, Cloudinary avatar, ảnh CLS SQL, kê đơn, EMR và báo cáo không liên quan hoàn tiền.
- **OUT_OF_SCOPE:** khám từ xa/slot/hold/reservation/video/LiveKit; toàn bộ quản lý/thực hiện hoàn tiền (request/duyệt/chi/xác nhận/bằng chứng/API/UI/job/permission/báo cáo hoàn/chờ hoàn). Không xây workflow thay thế.
- **Quyết định CLS:** chỉ bác sĩ phụ trách được chủ động hủy chỉ định chưa thu tiền và chưa bắt đầu; giữ kiểm tra trước tiếp nhận hiện hành. Đã thu tiền (kể cả một phần lịch sử), không tài khoản nào được chủ động hủy. Hệ thống tự hủy sau10 ngày từ lúc trả đủ nếu chưa bắt đầu, không tạo hoàn tiền; đã bắt đầu trong hạn tiếp tục được sau hạn. Không tự đổi dữ liệu/hạn cũ.
- **F02–F04 đã chốt:** giữ dòng CLS đã thanh toán khi hết hạn và hiển thị CLS hết hạn/hủy. MoMo muộn phân bổ nếu hóa đơn còn đủ điều kiện, không vượt phải thu; lưu đầy đủ thực thu xác minh, chống trùng. Phần thừa/không thể phân bổ giữ chứng cứ để đối soát và xử lý ngoài hệ thống, không module ngoại lệ/hoàn tiền. Complete cần FINAL, hết phải thu, CLS review hoặc hủy hợp lệ, không đơn DRAFT; tiền MoMo thừa chưa phân bổ không chặn.
- Hiện code/schema P26/main còn online/refund; OUT_OF_SCOPE không có nghĩa đã xóa. SCOPE_REFACTORING_AUDIT và R00 là snapshot trước thay scope lần này. Bảo toàn Payment/Event/Allocation và lịch sử chi hoàn; R07 thiết kế lưu giữ trước DROP; không sửa migration V1–V28, không reset/repair.

## Phạm vi và thứ tự áp dụng chỉ dẫn

- Yêu cầu hiện tại của người dùng quyết định phạm vi và ưu tiên. Quy tắc nghiệp vụ, bảo mật và dữ liệu của dự án vẫn theo hướng dẫn repo, tài liệu nghiệp vụ và API; nếu yêu cầu mới thay đổi một quyết định nghiệp vụ, làm rõ ảnh hưởng trước khi sửa phần phụ thuộc.
- `AGENTS.md` ở root quản lý quy trình chung, roadmap, nghiệp vụ, dữ liệu và kiểm chứng. `AGENTS.md` trong thư mục con chỉ bổ sung quy tắc cho thư mục đó, không thay đổi hợp đồng hoặc quy trình chung.
- Skill chỉ hướng dẫn phần chuyên môn của skill. Chỉ dùng phần phù hợp với yêu cầu và stack hiện tại; skill không mở rộng phạm vi công việc hoặc ghi đè quy tắc repo.
- Nếu tài liệu nghiệp vụ, schema, code hoặc API mâu thuẫn về một quyết định ảnh hưởng nghiệp vụ, nêu rõ nguồn và điểm khác nhau; dừng phần phụ thuộc cho tới khi có quyết định.

## Project Structure & Module Organization
- `frontend/src/` contains the React JavaScript UI; keep API calls in `services/`, imported images in `assets/`, and global styles in `index.css`. Static public assets belong in `frontend/public/`.
- `backend/src/main/java/com/suncare/clinic/` contains Spring Boot code, including `common/controller/HealthController.java`. Organize new business functionality by module.
- `backend/src/main/resources/` holds configuration and Flyway SQL migrations in `db/migration/`; backend tests live in `backend/src/test/java/`.
- `docs/` contains project handoffs, the single implementation ledger for Backend/DB/Web at `docs/implementation/PROGRESS.md` (`P00`–`P47`), and `database/SCHEMA_PLAN.md`. Check implementation against the relevant documents and update `PROGRESS.md` after significant milestones; do not create additional project-state ledgers for Backend/Web.
- `android/` contains the Kotlin + Jetpack Compose Android app; track Android-only progress separately in `android/ANDROID_PROGRESS.md` (`A00`–`Axx`) without duplicating Backend/DB status from `docs/implementation/PROGRESS.md`.

## Build, Test, and Development Commands
Run commands from the indicated directory, not the repository root.

In `frontend/`:
- `npm install` installs dependencies.
- `npm run dev` starts Vite on port 5173; `/api` proxies to port 8080.
- `npm run lint` runs ESLint, including React Hooks and Refresh rules.
- `npm run build` creates `dist/`; `npm run preview` previews that build.

In `backend/`, use Java 21 and the Maven wrapper:
- `.\mvnw.cmd spring-boot:run` starts the API.
- `.\mvnw.cmd test` runs default tests.
- `.\mvnw.cmd package` tests and builds the JAR in `target/`.
- `.\mvnw.cmd "-Dtest=SqlServerConnectivityIT" test` explicitly runs database integration checks.

## Coding Style & Naming Conventions
Use two-space indentation, single-quoted JavaScript strings, and no semicolons in frontend code. Keep React components PascalCase and functions camelCase. Retain JavaScript, Tailwind CSS v4, and Font Awesome. For Java, follow surrounding formatting; use four spaces in new classes, PascalCase classes, and camelCase methods. Name new migrations `V<number>__<snake_case_description>.sql`; preserve applied migrations.

## Testing Guidelines
Backend tests use JUnit Jupiter and Spring Boot testing. Use `*Tests` for default tests and `*IT` for explicitly invoked integration tests. The connectivity test requires configured SQL Server native authentication and asserts database `SuncareClinic` with 61 business tables in current code (older 58-table guidance is obsolete; R00 observed 63). No coverage threshold or frontend test runner is configured. Run lint/build for UI changes and manually verify responsive layout and `/api/health` success/error states.

## Commit & Pull Request Guidelines
History uses short descriptive subjects, such as `Create initial website`, without a consistent prefix convention. Write focused, action-oriented commits. PRs should describe changes, link relevant issues, report validation and database prerequisites, and include screenshots for UI changes.

## Security & Configuration
Keep credentials in ignored local configuration or environment variables. Never commit secrets or real patient data. Flyway is disabled by default; validate schema changes against the `migrationtest` database before deliberately using `migrationmain`.

## Cách làm việc cho đồ án và các phiên tiếp theo

Phần này hướng dẫn triển khai từng bước; danh sách bên dưới là kế hoạch, **không phải tính năng đã hoàn thành**. Trao đổi, giải thích và bàn giao bằng tiếng Việt. Mục tiêu là code sinh viên có thể đọc, hiểu và trình bày khi bảo vệ đồ án, nhưng vẫn đúng nghiệp vụ và bảo vệ dữ liệu.

### Đọc gì trước khi bắt đầu

1. Đọc `AGENTS.md`, chạy `git status --short`, xem code của phần sắp làm; giữ nguyên thay đổi đang có của người dùng.
2. Đọc `docs/implementation/PROGRESS.md` để chọn việc tiếp theo. Đây là sổ tiến độ duy nhất; không sinh thêm `PROJECT_STATE_3`, `_4` qua mỗi phiên.
3. Đọc `docs/PROJECT_STATE_2.md` để biết mốc bàn giao database ngày 2026-11-02. `docs/PROJECT_STATE.md` là tài liệu cũ, có nội dung chưa cập nhật; không lấy đó làm lý do tạo lại database.
4. Đọc tài liệu liên quan đến việc đang làm: `01-nghiep-vu.md` (phạm vi/quyết định), `02-erd.md` (quan hệ), `03-tu-dien-du-lieu.md` (dữ liệu), `04-trang-thai-phan-quyen.md` (quyền/trạng thái), `05-giao-dich-rang-buoc.md` (transaction), `06-bao-cao-kiem-chung.md` (báo cáo/AT01–AT49), trong `docs/`.
5. Đối chiếu với SQL trong `backend/src/main/resources/db/migration/` và `docs/database/SCHEMA_PLAN.md`. Các tài liệu 01–06 hiện đã có trong repository; không cần lấy bản ở folder `Suncare` bên ngoài.

Code và SQL cho biết hiện trạng triển khai; tài liệu 01–06 cho biết yêu cầu cần đạt. Nếu mâu thuẫn, ghi rõ file/cột/quy tắc và hỏi về quyết định nghiệp vụ bị ảnh hưởng; không tự sửa yêu cầu để khớp code. Mốc database trong handoff là kết quả được ghi nhận trước đó, không phải bằng chứng vừa chạy kiểm thử ở phiên hiện tại.

### Quy tắc chia việc và kết thúc phiên

- Khi người dùng nói “làm tiếp”, chọn việc chưa xong đầu tiên có đủ điều kiện trong `PROGRESS.md`; nếu chưa có thì bắt đầu `P00`. Nếu người dùng chỉ định việc khác, kiểm tra phụ thuộc trước.
- Mặc định hoàn thành **một việc nhỏ có mã** mỗi lượt yêu cầu. Không tự triển khai toàn bộ roadmap. Việc lớn tiếp tục chia thành `Pxx.a`, `Pxx.b` với đầu ra và kiểm tra riêng trước khi code.
- Trước khi sửa, nêu ngắn gọn mục tiêu, file dự kiến và cách kiểm tra. Tự xử lý lựa chọn kỹ thuật thông thường; chỉ hỏi khi thiếu quyết định ảnh hưởng nghiệp vụ/phạm vi. Không hỏi xác nhận lại cho từng file.
- Hoàn thành xuyên suốt phạm vi đã chọn: code, kiểm tra phù hợp, cập nhật tiến độ và giải thích. Nếu việc chỉ làm API, ghi rõ UI còn ở bước sau; không đánh dấu toàn bộ chức năng hoàn thành.
- Nếu thiếu SQL Server, cấu hình hoặc tài khoản dịch vụ: ghi chính xác phần đã làm, phần chưa kiểm tra và cách tiếp tục. Không báo PASS từ việc chỉ đọc code hoặc dùng mock.
- Cuối phiên báo mã việc, thay đổi chính, cách chạy/thử, kết quả, vấn đề còn lại và đúng một việc tiếp theo. Không tự commit/push nếu chưa được yêu cầu.

### Code đơn giản, đúng folder đã chia

- Backend giữ `com.suncare.clinic.modules.<module>`; tạo `controller/`, `service/`, `repository/`, `dto/`, `model/` bên trong module khi cần. Ví dụ: `modules/account/service/RegistrationService.java`. Không tạo trước hàng loạt class cho cả 58 bảng.
- Controller nhận/validate request và trả HTTP; Service xử lý nghiệp vụ/transaction; Repository chứa SQL tham số hóa. Ưu tiên `JdbcTemplate` hoặc `NamedParameterJdbcTemplate` theo dependency JDBC hiện có. Không tự thêm JPA/Hibernate hay đổi cách truy cập DB giữa chừng.
- Dùng class cụ thể, constructor injection, DTO có tên rõ nghĩa và mapping tường minh. Không bắt buộc interface + implementation cho mỗi service; tránh generic CRUD framework, microservices, CQRS, event bus hoặc abstraction chưa có nhu cầu.
- Dùng `common/config`, `common/exception`, `common/response` cho cấu hình, xử lý lỗi và cấu trúc phản hồi thực sự dùng chung. Không nhét toàn bộ nghiệp vụ vào `common` hoặc `HealthController`.
- Frontend giữ `features/<module>/` cho màn hình/component riêng; `components/ui/` cho thành phần dùng chung, `components/layout/` cho khung trang, `services/` cho gọi API, `routes/` cho điều hướng, `hooks/` và `utils/` khi có nhu cầu dùng lại. Giữ `App.jsx` gọn dần theo tính năng đang làm.
- Ưu tiên function component, `useState`, `useEffect`, `fetch`; không tự thêm Redux hoặc thư viện form/UI lớn. Thêm dependency chỉ khi bước hiện tại cần, giải thích mục đích. Không chuyển sang TypeScript.
- Tên biến/class tiếng Anh rõ nghĩa, giao diện và thông báo dễ hiểu bằng tiếng Việt. Comment ngắn giải thích quy tắc khó, nhất là khóa/tiền/trạng thái; tránh comment lặp lại từng dòng code. Không cố tình làm code kém chất lượng để “giống sinh viên”.

### Phân công module theo schema

| Module backend / feature frontend | Trách nhiệm chính | SQL tham chiếu |
|---|---|---|
| `account` | Patient, Staff, Account, Role, Permission, cấp/khóa tài khoản | V1–V2 |
| `organization` | Khoa, chuyên khoa, phòng, phân khoa/chuyên khoa/trưởng khoa | V1–V2 |
| `scheduling` | Ca, lịch làm việc, phân công/công bố ONSITE/LAB | V3, V5 |
| `appointment` | Tìm/đặt trực tiếp Web/Android, Appointment/event và triệu chứng PrevisitResponse | V5 |
| `encounter` | Bắt đầu khám, tiền sử/dị ứng, snapshot, sinh hiệu, chẩn đoán, hoàn tất | V6 |
| `clinical` | Danh mục Service/giá CLS/phòng phục vụ, chỉ định, queue, kết quả, review | V3, V7 |
| `prescription` | Danh mục Drug, đơn và chi tiết đơn | V8 |
| `billing` | Giá khám trực tiếp theo bác sĩ, hóa đơn, CASH/MoMo QR và phân bổ; hoàn tiền OUT_OF_SCOPE | V3, V9 |
| `medicalrecord` | Truy vấn EMR từ hồ sơ đã có, không tạo bảng EMR sao chép | V5–V8 |
| `media` | Ảnh CLS SQL VARBINARY(MAX), FileObject/quyền truy cập; avatar Cloudinary thuộc P39 riêng | V4, V7, V25 |
| `video` | OUT_OF_SCOPE: module/DDL hiện hữu cần loại sau xử lý caller/lịch sử | V10/V26 lịch sử |
| `reporting` | Dashboard, CSV đúng phạm vi; tổng hợp không cộng trùng | V11 và các bảng nghiệp vụ |

Service giá CLS và giá khám cần thống nhất kiểm tra hiệu lực, không viết hai cách tính tiền khác nhau. `SystemSetting`, `CommandReceipt`, `AuditEvent` ở V4 là phần hỗ trợ dùng chung; chỉ thêm mã hỗ trợ khi use case cần, không xây framework tổng quát.

### Những quy tắc không được đơn giản hóa sai

- Giữ phạm vi một cơ sở ngoại trú; không thêm nội trú, BHYT, tồn kho/bán thuốc, giảm giá, kế toán hay hóa đơn thuế.
- Một Account thuộc Patient **hoặc** Staff; chỉ bệnh nhân tự đăng ký. Role thực tế là `PATIENT`, `DOCTOR`, `LAB_STAFF`, `DEPARTMENT_HEAD`, `CASHIER`, `SYSTEM_ADMIN`; `STAFF` là account type, không phải role trong SQL. `DEPARTMENT_HEAD` là quyền bổ sung cho `DOCTOR`; phân công trưởng khoa mới xác định khoa và thời hạn.
- Phân quyền ở backend theo hành động **và** chủ sở hữu/bác sĩ phụ trách/khoa/phòng trực. Ẩn nút frontend không thay kiểm tra quyền; admin không tự có quyền sửa bệnh án. Khóa tài khoản/thu hồi role phải có hiệu lực ở request tiếp theo.
- Trực tiếp chọn chuyên khoa/ngày/ca và có thể chọn bác sĩ. Nếu không chọn, hệ thống phân theo tỷ lệ lượt đặt/sức chứa, hòa theo mã; bác sĩ được chọn phải thuộc lịch công bố đúng chuyên khoa/ngày/ca, còn chỗ và có giá hiệu lực. Không cho bệnh nhân hủy hoặc đổi lịch trực tiếp.
- Khám từ xa OUT_OF_SCOPE. Đặt trực tiếp tạo Appointment+Encounter trước thanh toán, giữ triệu chứng lúc đặt; MoMo chỉ thanh toán invoice, không xác nhận booking.
- Phí khám chỉ thu một lần; CLS phát sinh sau hóa đơn đã phát hành có hóa đơn bổ sung. Phân bổ tiền theo dòng; thu một phần chưa đồng nghĩa mọi chỉ định đã trả đủ. Chỉ CASHIER xác nhận tiền mặt, MoMo do hệ thống xác minh.
- CLS đủ tiền mới READY; lab xác nhận có mặt mới vào queue. Hạn mặc định 10 ngày chốt lúc trả đủ; hoãn giữ Order/Encounter/tiền/hạn. Hệ thống tự hủy Order hết10 ngày nếu chưa bắt đầu, không hoàn tiền; giữ nguyên InvoiceLine đã trả theo F02 và hiển thị CLS hết hạn/hủy, không tự sửa dòng thu. Đã bắt đầu trong hạn được tiếp tục.
- Hoàn tất khám cần chẩn đoán FINAL, kết quả hiện hành đã review hoặc chỉ định đã hủy, không còn khoản phải thu/đơn DRAFT. Đơn thuốc không bắt buộc. Không có điều kiện chờ hoàn ở đích; CLS hết hạn đã hủy hợp lệ được Complete; tiền MoMo thừa chưa phân bổ không chặn nếu mọi điều kiện trên đạt.
- Không sửa đè kết quả/đơn/chứng từ đã phát hành hoặc xóa lịch sử thu/hoàn/event. Đính chính kết quả bằng phiên bản mới; giữ snapshot tên/giá/liều, truy mã định danh qua FK.
- Dùng `BigDecimal` cho tiền, UTC cho thời điểm và `Asia/Saigon` cho ngày hiển thị/lọc; `rowversion` là dữ liệu nhị phân chống mất cập nhật. Không dùng `double` tính tiền hay coi `rowversion` là ngày giờ.
- Các thao tác nhiều bảng có transaction, event/audit theo tài liệu 04–05; chống đặt trùng và thu trùng bằng khóa SQL/idempotency; bảo toàn dấu vết chi hoàn lịch sử. Không chỉ “SELECT rồi INSERT” hoặc chặn double-click. Không giữ transaction khi gọi MoMo, upload hay tạo bản in.
- Không sửa migration V1–V28 hiện có hoặc các migration đã áp dụng khác; thay schema bằng phiên bản tiếp theo còn trống sau khi đối chiếu. Không tự reset database hoặc chạy lại migration chính để bắt đầu phiên. Kiểm thử ghi dữ liệu trên database thử với dữ liệu giả.

## Lộ trình công việc nhỏ

Thực hiện theo thứ tự phụ thuộc dưới đây. Mỗi hàng là một đầu ra riêng; màn hình phải có trạng thái tải/rỗng/lỗi/thành công và gọi API thật khi được đánh dấu hoàn thành. Các mã AT tham chiếu `docs/06-bao-cao-kiem-chung.md`, là yêu cầu kiểm chứng chứ chưa là kết quả PASS.

### Giai đoạn A — Nền tảng và tài khoản

| Mã | Việc và điều kiện nghiệm thu |
|---|---|
| P00 | Lập `PROGRESS.md`, xác minh hiện trạng/source và lệnh build/test nền; tách lỗi môi trường khỏi lỗi code, ghi điểm chưa chốt trước P02/P04. |
| P01 | Tạo xử lý lỗi/validation dùng chung tối thiểu; request sai trả lỗi rõ ràng, không lộ stack trace/secret, Health API vẫn chạy. |
| P02 | Tạo migration V12 cho `AccountRole.granted_by` nullable; đăng ký công khai/bootstrap để NULL, admin gán role staff ghi ID admin. Chuẩn bị role/permission và bootstrap admin trên môi trường phát triển; chạy lại không nhân đôi, không hardcode mật khẩu. Thử migration ở DB thử trước DB chính. |
| P03 | API đăng ký Patient + Account + AccountRole trong một transaction, hash mật khẩu; kiểm tra trùng login, rollback và chặn tự cấp role/staff_id (TX01, AT01–02). |
| P04 | Đăng nhập/đăng xuất/xem tài khoản hiện tại bằng Spring Security; ghi lựa chọn session hoặc token, kiểm tra tài khoản khóa và thu hồi quyền ở request tiếp theo. Không tự viết thuật toán mã hóa. |
| P05 | UI đăng ký/đăng nhập, khung điều hướng theo quyền trong folder hiện có; thử hợp lệ, sai thông tin, chưa đăng nhập và đăng xuất. |
| P06 | API và UI xem/sửa hồ sơ cá nhân được phép; không sửa type/role/liên kết hồ sơ qua request, không truy cập hồ sơ người khác. Chưa cần upload ảnh. |
| P07 | Admin tạo Staff + Account, gán/thu hồi role và khóa tài khoản; UI quản lý tối thiểu, rollback khi lỗi, kiểm tra tài khoản đa role đúng phạm vi (AT03). |

### Giai đoạn B — Danh mục, lịch và đặt trực tiếp

| Mã | Việc và điều kiện nghiệm thu |
|---|---|
| P08 | Quản lý Department/Specialty và liên kết; API + UI danh sách/form, mã duy nhất và ngừng hoạt động thay xóa lịch sử. |
| P09 | Quản lý Room CONSULTATION/LAB; loại ONLINE khỏi hợp đồng đích, giữ lịch sử và quyền khoa/phòng. |
| P10 | Phân khoa/chuyên khoa/trưởng khoa cho Staff; chặn khoảng hiệu lực chồng nhau, giữ lịch sử và giới hạn quyền trưởng khoa. |
| P11 | Danh mục Service, RoomService và giá CLS; kiểm tra loại dịch vụ, phòng hỗ trợ, giá dương và khoảng hiệu lực. |
| P12 | Giá khám trực tiếp theo bác sĩ và ShiftDefinition; giá CLS không doctor/mode; không tự đặt giờ/giá thật. |
| P13 | Lịch DRAFT/WorkAssignment ONSITE/LAB; CRUD đợt/phân công ưu tiên P1 theo P14.c/e, batch nguyên tử và kiểm quyền/khoa/phòng; không remote. Bỏ đợt giữ CANCELLED/audit. |
| P14 | P14.a/b/c.1/c.2/d DONE theo bằng chứng PROGRESS: G1–G3, V29, Backend nháp/Room X/consumer ACTIVE/bảo vệ danh mục. Còn P14.e P1 gộp workspace + read API + UI CRUD/công bố/X + browser; P14.f/g P2 gộp điều chỉnh PUBLISHED + UI + race booking/LAB + hồi quy/bàn giao, chờ phê duyệt từng gói. Thời gian chỉ cảnh báo/xác nhận, giữ quyền/nhiệm kỳ/lịch sử/tiền/concurrency/version/idempotency (TX02, AT08); chưa coi cả module hoàn thành. |
| P15 | API + UI tra cứu bác sĩ/lịch trực tiếp còn chỗ; tìm theo bác sĩ/chuyên khoa/ngày/ca, mở lịch ca theo từng bác sĩ; dùng lịch công bố và giá còn hiệu lực. |
| P16 | Đặt trực tiếp tạo Appointment + Encounter/event nguyên tử; nếu có doctorId thì kiểm tra bác sĩ/phân công/sức chứa/giá, nếu không thì tự phân cân bằng; kiểm tra retry và hai request giành chỗ cuối (TX03, AT04–06, AT17, AT45). |
| P17 | Lịch trực tiếp của bệnh nhân/bác sĩ đúng quyền Web/Android; không slot remote, không đổi/hủy trực tiếp. |

### Giai đoạn C — Khám trực tiếp và thu tiền cơ bản

| Mã | Việc và điều kiện nghiệm thu |
|---|---|
| P18 | Hồ sơ tiền sử/dị ứng và bắt đầu Encounter; bác sĩ đúng phân công, snapshot một lần, ghi event. |
| P19 | UI khám và API ghi sinh hiệu, ghi chú, chẩn đoán sơ bộ/FINAL; validate dữ liệu và không sửa lượt khám ngoài quyền. |
| P20 | Bác sĩ lập/phát hành hóa đơn phí khám trực tiếp, chốt snapshot; chặn phí khám lần hai, không cần CLS mới lập hóa đơn. |
| P21 | Thu ngân thu tiền mặt và phân bổ theo dòng; UI số dư, chống thu vượt/retry; chuẩn bị test thu một phần (TX05, AT21, AT45). |
| P22 | Danh mục thuốc rồi đơn DRAFT/ISSUED: tách thành hai việc con; validate liều/số lượng, snapshot, bản phát hành bất biến. |
| P23 | Hoàn tất trực tiếp không CLS với FINAL/hết nợ/không đơn DRAFT; đơn không bắt buộc (AT18/34). Tiền thừa chưa phân bổ không chặn khi đã hết khoản phải thu; CLS hết hạn hủy hợp lệ được chấp nhận. |

### Giai đoạn D — Chỉ định, kết quả và hoàn tiền

| Mã | Việc và điều kiện nghiệm thu |
|---|---|
| P24 | Tạo ClinicalOrder và dòng hóa đơn nháp nguyên tử, giữ giá; sau phát hành tạo hóa đơn bổ sung. Thu đủ từng dòng mới READY và chốt hạn (TX07, AT20–23, AT26). |
| P25 | Lab check-in → queue → tiếp nhận → bắt đầu; API + UI đúng phòng/lịch trực, kiểm tra hạn dưới khóa và một queue active/order (TX08, AT24, AT27–28). |
| P26 | Hoãn/quay lại CLS và Encounter WAITING_CLS; giữ cùng chỉ định, không thu lại hoặc gia hạn (AT25). |
j
| P27 | Kết quả CLS DRAFT/CONFIRMED/PUBLISHED, phiên bản/ảnh/quyền và bất biến; giữ kiểm chứng AT35/47, đính chính theo quyết định riêng. |
| P28 | Bác sĩ review đúng phiên bản và hoàn tất Encounter có CLS; không review chéo lượt khám, kết quả mới cần review mới (TX10, AT34–36). |
| P29 | Chỉ bác sĩ phụ trách chủ động hủy CLS chưa thu/chưa bắt đầu và trước tiếp nhận. Sau thu không tài khoản nào chủ động hủy; SYSTEM tự hủy sau10 ngày từ trả đủ nếu chưa bắt đầu, không RefundRequest. InvoiceLine đã trả chờ quyết định (TX09/AT28–32/49). |
| P30 | OUT_OF_SCOPE — toàn bộ quản lý/thực hiện hoàn tiền, mọi hình thức và API/UI/job/permission/báo cáo; bảo toàn lịch sử, không workflow thay thế. |

### Giai đoạn E — MoMo và khám online

| Mã | Việc và điều kiện nghiệm thu |
|---|---|
| P31 | MoMo Sandbox chỉ tạo PaymentRequest/QR trên hóa đơn in trực tiếp/CLS đã phát hành; snapshot/amount/request cố định, merchant/IPN local; không xác nhận booking. |
| P32 | Xác minh callback/đối soát QR invoice, PaymentEvent/Payment/Allocation, retry/CASH race; tiền muộn phân bổ khi invoice còn đủ điều kiện; thừa/không phân bổ giữ thực thu để đối soát ngoài hệ thống, không tạo hoàn hoặc booking (TX05, AT12/13/22). |
| P33 | OUT_OF_SCOPE — tìm/chọn slot khám từ xa, hold/reservation/invoice hold. |
| P34 | OUT_OF_SCOPE — xác nhận booking online sau MoMo và xử lý hold hết hạn. |
| P35 | OUT_OF_SCOPE — hủy online24h/giải phóng slot/hoàn phí. |
| P36 | OUT_OF_SCOPE — bảng khai/khám từ xa; giữ triệu chứng đặt trực tiếp và Encounter/CLS dùng chung. |
| P37 | OUT_OF_SCOPE — video/LiveKit/token/phòng/participation/SDK/config. |
| P38 | OUT_OF_SCOPE — no-show online hiện có; vắng trực tiếp chưa chốt, không đổi guard để tự bật. |

### Giai đoạn F — Tệp, hồ sơ, báo cáo và bàn giao

| Mã | Việc và điều kiện nghiệm thu |
|---|---|
| P39 | Upload avatar qua Cloudinary, thay ảnh đúng quyền/version; DB lỗi không xóa ảnh cũ, DB chỉ lưu URL/public_id (AT46). |
| P40 | Ảnh CLS SQL VARBINARY(MAX) gắn ResultVersion,5 ảnh/kết quả,5 MiB/ảnh JPG/JPEG/PNG; API bytes có kiểm tra quyền, chỉ upload/xóa DRAFT, khóa CONFIRMED/PUBLISHED. P40.a làm sớm theo quyết định2026-11-29; đính chính dùng successor ở bước riêng sau khi chốt quy trình (AT35, AT47). |
| P41 | EMR cho bệnh nhân/bác sĩ đúng phạm vi, chỉ trả nội dung được công bố; không tạo bản sao bệnh án, không lộ draft/file người khác (AT37–38, AT48). |
| P42 | In HTML/PDF hóa đơn nội bộ snapshot và QR MoMo PaymentRequest hiện hành; hết hạn/đã trả không trình bày như còn thu được (AT43). |
| P43 | Báo cáo lượt khám/lịch/CLS/thu tiền/workload theo quyền, ngày VN, không nhân JOIN; báo cáo hoàn/chờ hoàn OUT_OF_SCOPE. |
| P44 | CSV từ các truy vấn đã kiểm tra; UTF-8 BOM, quoting, chống công thức, lọc quyền phía server và audit xuất (AT42). |
| P45 | Dữ liệu giả/checklist giữ mã AT; OUT_OF_SCOPE remote/refund, ca tiền theo F03/F04 đã chốt; SQL Server thật, hai kết nối cạnh tranh. |
| P46 | Demo đầu-cuối trực tiếp Web/Android, CASH và MoMo QR hóa đơn, responsive/role/local; không video/hoàn tiền. |
| P47 | Tài liệu kiến trúc/API/ERD/test/giới hạn theo R01; chỉ tuyên bố phần có bằng chứng, không DONE tính năng loại bỏ. |

P24 dùng P20–P21. P29 giữ hủy/hết hạn theo quyết định mới, bỏ hoàn; phần InvoiceLine đã trả chờ quyết định. P30/P33–P38 online OUT_OF_SCOPE; P31–P32 chỉ QR hóa đơn in, không mock thành tích hợp thật.

## Kiểm tra và mẫu bàn giao bắt buộc

Một việc chỉ `DONE` khi đầu ra đúng phạm vi, kiểm tra liên quan đạt và tiến độ được cập nhật. API ghi dữ liệu cần thử thành công, input sai, sai quyền/chủ sở hữu và rollback khi có nhiều bước. Tính năng tranh chấp cần kiểm thử SQL Server thật; unit test không thay được kiểm tra khóa/ràng buộc. UI cần lint/build và thử luồng thực tế; không chạy toàn bộ AT01–AT49 sau mỗi thay đổi nhỏ.

`SqlServerConnectivityIT` hiện hardcode tên `SuncareClinic` và 61 bảng trong code hiện tại (R00 thấy63, hướng dẫn58 cũ). Không chỉ đổi sang profile `migrationtest` rồi kỳ vọng test này qua; chuẩn bị cấu hình/assertion phù hợp cho test nghiệp vụ trên DB thử. `.\mvnw.cmd test` không tự chạy tên `*IT`; ghi lệnh chạy đích danh. Không điều chỉnh assertion chỉ để che lỗi schema.

Mẫu ghi trong `docs/implementation/PROGRESS.md` (tạo từ P00, cập nhật cùng thay đổi):

```markdown
# Tiến độ triển khai Suncare Clinic
Cập nhật: YYYY-MM-DD
Việc hiện tại: Pxx — tên việc
Trạng thái: TODO | IN_PROGRESS | BLOCKED | DONE | OUT_OF_SCOPE

## Kết quả phiên này
- Phạm vi và file đã thay đổi:
- API/UI/migration đã thêm:
- Quyết định kỹ thuật và lý do:
- Kiểm tra: lệnh, môi trường/database, kết quả thực tế, AT liên quan.
- Chưa kiểm tra/lỗi còn lại/đầu vào còn thiếu:

## Danh sách công việc
| Mã | Trạng thái | Bằng chứng / việc còn lại |
|---|---|---|
| P00 | ... | ... |

## Bàn giao phiên sau
- Việc tiếp theo: Pxx — một mục tiêu cụ thể.
- Đọc trước: các file liên quan.
- Điều kiện cần / câu hỏi chưa chốt:
- Cách kiểm tra và kết quả mong đợi:
```

### Những điểm cần hỏi đúng thời điểm

- Quyết định 2026-11-02 của chủ dự án: bệnh nhân tự đăng ký được để `AccountRole.granted_by = NULL`; bootstrap admin cũng để NULL vì chưa có tài khoản cấp quyền. Admin gán role nhân viên phải ghi ID tài khoản admin. V12 đã đổi cột thành nullable và seed role/permission trên DB thử rồi DB chính; V1–V11 giữ nguyên. Tài khoản admin trên DB chính chỉ tạo khi chủ dự án nhập mật khẩu qua biến môi trường.
- Trước P04: nếu môn học có yêu cầu bắt buộc về JWT/session hoặc thư viện, hỏi một lần và ghi quyết định; nếu không có thì chọn giải pháp đơn giản, nhất quán với yêu cầu thu hồi quyền.
- Trước cấu hình lịch/giá: giờ ca, sức chứa, giá thật; dữ liệu demo phải ghi rõ là giả. Không tự đặt chính sách bác sĩ nghỉ đột xuất, đổi phân công đã có bệnh nhân.
- Trước P31–P32/P39: merchant/IPN/QR hóa đơn in, Cloudinary và giới hạn tệp; secret chỉ local/env. P30/P37 OUT_OF_SCOPE. Chốt ngoại lệ tiền đã thu ở docs01 trước phần phụ thuộc; không hỏi lại phạm vi đã quyết định.
- Trước P38/P40: chính sách vắng mặt trực tiếp và thông báo/xử lý đính chính kết quả sau hoàn tất khám còn mở trong tài liệu 01. Chỉ dừng phần phụ thuộc câu trả lời; tiếp tục phần độc lập nếu có.
