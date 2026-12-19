# Sunclinic Web — Demo release checklist

## DEMO.RELEASE.CLOSE — kiểm tra trước hạn,06/12/2026 18:47

- PASS: launcher Check xác nhận backend18081/health và Web5190. SELECT DB_NAME() trả `SuncareClinicMigrationTest` tại `LAPTOP-LB9NCPGI\SQLEXPRESS`. Không kết nối ghi DB chính, không tạo thêm lịch/lượt khám/thanh toán trong bước này.
- PASS: Encounter2849 và2850 vẫn COMPLETED. Assignment7192/7193 ngày07/12 còn ACTIVE, lịch PUBLISHED, đúng bác sĩ4402/phòng5038 và LAB4404/phòng5039. Giờ sáng08:00–12:00 không đổi; patient availability bác sĩ4402 trả24 chỗ, phí khám100000.
- PENDING, chưa đến hạn: AFTERNOON590 vẫn18:00–23:59 theo phê duyệt kiểm thử tối; helper31568 và backend16584 còn chạy, error log hiện trống. Chưa thể nghiệm thu khôi phục14:00–18:00 lúc18:47; không kết thúc ca đang phục vụ kiểm thử trước hạn hoặc đổi đồng hồ để ép PASS. Thời điểm dự kiến gọi API khôi phục:23:59:05.
- Evidence: `backend/target/release-close-preflight.json`. Không chạy lại lint/build/backend tests vì không thay code; Portal smoke được kiểm lại riêng trong bước chốt.
- Browser smoke kiểm lại7 Portal/6 tài khoản PASS, patient EMR/ảnh/đơn PASS, mobile375 PASS, không lỗi API/JS; `backend/target/release-p0-browser/report.json`.

### Hướng dẫn trình diễn

1. Mở **http://127.0.0.1:5190**, dùng6 tài khoản trong bảng bên dưới; demo.doctor chuyển được Portal Bác sĩ/Trưởng khoa. Không dùng8080 vì đó là backend DB cũ.
2. Để trình bày hồ sơ hoàn chỉnh có CLS: đăng nhập demo.patient → Lịch sử khám → mã `ENC261206400908735E05`; xem chẩn đoán J06.9, kết quả/ảnh và đơn340. Bác sĩ mở cùng mã để xem review và bản in. Hồ sơ này đã hoàn tất, không dùng lại để sửa bệnh án.
3. Hồ sơ không CLS: demo.rebuild.patient02 → mã `ENC2612065AE5A891A765`; đơn341. Mật khẩu tài khoản rebuild lấy từ kho local đã nêu, không đưa vào Git.
4. Nếu trình diễn một lượt mới, dùng bệnh nhân DEMO chưa đặt cùng ca/bác sĩ; chọn DEMO General, demo.doctor, ca hiện tại trước23:59 hoặc sáng07/12. Theo luồng đã nghiệm thu: khám → chỉ định3048 nếu cần → phát hành hóa đơn → thu ngân CASH → demo.lab tiếp nhận/thực hiện tại5039 trong giờ ca → phát hành kết quả → bác sĩ review/FINAL/đơn/Complete → EMR. Không tự nhập thuốc/liều ngoài template DEMO đã được duyệt.
5. Trong luồng không CLS, nút Complete ở bước **Viện phí**, sau bước Chẩn đoán và điều trị. In đơn sau ISSUED. ID Encounter là mã DB, không trình bày như STT theo ngày/phòng.
6. Giữ máy thức/backend chạy đến sau23:59. Kiểm `backend/target/release-evening.json`: chỉ coi hoàn tất khôi phục khi status=`EXPIRED_AND_SHIFT_RESTORED`, restoreStatus=`PASS_14_00_18_00`, rồi kiểm API/SQL đọc lại. Nếu status BLOCKED hoặc process mất, xem log và xử lý qua API Test hiện có; không SQL đổi trạng thái hoặc xóa lịch sử.

**Việc tiếp theo duy nhất vẫn là xác minh phần sau hạn của DEMO.RELEASE.CLOSE**, không cần duyệt lại thao tác khôi phục đã được cho phép. Chỉ phần xác nhận thành công phải chờ thời gian thực sau23:59; helper đang chạy độc lập, chưa bảo đảm thành công nếu máy/backend bị dừng.

---

## P1 — 06/12/2026,18:38–18:44 — hai luồng cốt lõi PASS

**Có thể demo Web bằng CASH trên http://127.0.0.1:5190**, backend18081 kết nối `SuncareClinicMigrationTest` V30. Các phần bên dưới là lịch sử chuẩn bị; trạng thái BLOCKED bởi giờ ca đã được giải quyết bằng ca tối tạm được người dùng duyệt. Chưa nghiệm thu sản phẩm production hoặc SePay LIVE.

| Kiểm tra | Kết quả | Bằng chứng |
| --- | --- | --- |
| Backup mới trước đặt khám | PASS | `release-e2e-before-20261206T113823Z.bak`, COPY_ONLY/CHECKSUM/VERIFYONLY; SHA256 `4995e842384aaaa6e2ebb2579abfcfc0e75243b8441d952a38ccc50613ad73e0` |
| Không CLS | PASS | Encounter2850 `ENC2612065AE5A891A765`, Invoice2799, Payment1693 CASH100000, Prescription341 ISSUED, FINAL/điều trị/Complete/EMR |
| Có CLS | PASS | Encounter2849 `ENC261206400908735E05`, Invoice2798, Payment1692 CASH150000, Order2377 Service3048, Result627 PUBLISHED v1, Review đúng phiên bản, Prescription340 ISSUED, Complete/EMR |
| Chặn nghiệp vụ CLS | PASS | Chưa thu đủ không accept; CASH thiếu1đ bị chặn và không tạo Payment; đủ tiền mới READY, hạn10 ngày; điều trị trước review bị409; booking/start/CASH/Complete replay không tạo trùng |
| LAB và ảnh | PASS | Queue578 DONE, accepted_by4404 demo.lab đúng ca/phòng5039; upload ảnh thật, confirm/publish bằng Web; ảnh đã phát hành không xóa được |
| In | PASS | Mỗi lượt có PDF đơn thuốc và chẩn đoán, A4, đúng mã Encounter/J06.9/mã đơn; responsive320/375/768/1280; không pageerror |
| Patient EMR | PASS | Hai chủ hồ sơ xem đúng lượt mới bằng UI/API; demo.patient xem2849, demo.rebuild.patient02 xem2850 |
| Portal/Dashboard | PASS | Browser7 phiên bằng6 tài khoản, Admin/doctor/2head/patient/LAB/cashier; dữ liệu thật, mobile375, không lỗi API/JS |
| FK và thu tiền | PASS | Toàn bộ snapshot không có FK/CommandReceipt mồ côi; hai hóa đơn khớp dòng/Payment/Allocation, tổng250000, không nợ, một phí khám/lượt |
| Bảo toàn | PASS | 35 dòng P16/SePay còn đủ;1636 dòng cũ của26 bảng khớp fingerprint trước E2E;17680 AuditEvent và danh mục/Staff khớp từng dòng với clone trước ca tối; không ghi DB chính |
| STT ngày/phòng | Chưa triển khai | Không tích hợp API/UI, không V31, ID Encounter không phải STT |
| Khôi phục cấu hình ca | PENDING | Helper PID31568 chờ23:59:05; chưa xác minh thành công. Giữ máy và backend16584 chạy |

Đặt khám, bắt đầu khám, ghi lâm sàng, lập/phát hành hóa đơn, CASH và LAB accept/start được kiểm qua API nghiệp vụ thật. Nhập/phát hành kết quả, upload, review, FINAL/điều trị, đơn thuốc, in, Complete và EMR được kiểm qua browser thật. Đây không phải tuyên bố mọi bước booking/CASH đã được click lại trên giao diện trong lượt kiểm này. Luồng mới chỉ dùng Service3048 dạng LAB văn bản, không phải nghiệm thu lại CBC/X-quang cấu trúc đầy đủ. Nội dung lâm sàng/thuốc DEMO dùng dữ liệu đã được duyệt; không diễn giải ảnh thành kết luận y khoa.

**Ảnh thực tế:** nguồn `D:/Nam_4/Project_1/Images/X-Quang/X-quang_nguc_thang.png`; ứng dụng xử lý lại thành416627 bytes. FileObject230 → ResultAttachment.result_version_id627 → ResultVersion.order_id2377 → ClinicalOrder.encounter_id2849. Bytes nằm ở **dbo.FileObject.binary_data (VARBINARY(MAX))**; metadata ở FileObject và ResultAttachment, delivery_type=database, URL/Cloudinary=NULL. SHA256 `342b4c438dc97726f87b463269ee9cd9ef456795475827c85684a731b5950398`; tải qua LAB/doctor/patient khớp SQL; truy cập chéo Encounter bị404. Không có file ảnh rời trên ổ uploads. File dữ liệu SQL: `C:/Program Files/Microsoft SQL Server/MSSQL16.SQLEXPRESS/MSSQL/DATA/SuncareClinicMigrationTest.mdf`.

Không phát hiện lỗi sản phẩm cần sửa trong hai luồng này. Script kiểm thử không CLS ban đầu giả định có tab CLS/nút Complete ở bước điều trị; đã sửa script sang tab Viện phí theo UI hiện tại và chạy lại PASS, không sửa ứng dụng hoặc bypass validation. Lint/build/default backend32 tests đã PASS ở18:13–18:14; không thay code sản phẩm sau đó nên không chạy lặp lại. Cảnh báo build chunk>500kB giữ nguyên.

Evidence ignored: `backend/target/release-e2e-final.json`, `release-e2e-cls.json`, `release-e2e-no-cls.json`, hai thư mục `release-e2e-*-browser` chứa PDF/screenshot; `release-p0-browser/report.json` là smoke Portal chạy lại sau E2E. Không commit secret. Đối chiếu baseline working tree P0:367/368 đường dẫn cũ giữ hash, chỉ PROGRESS được cập nhật có chủ đích; checklist/helper/launcher là file mới từ sprint. Không sửa PLAN/MANIFEST, Backend/UI/schema/migration trong lượt này.

**Bước tiếp theo duy nhất — DEMO.RELEASE.CLOSE:** kiểm tác vụ khôi phục sau23:59, xác minh AFTERNOON trở về14:00–18:00, ca tối hết hiệu lực và ca sáng07/12 vẫn hợp lệ; chốt hướng dẫn trình diễn. Điều kiện: máy/backend Test tiếp tục chạy, không dùng8080 hoặc bật SePay LIVE. Prompt: “Kiểm tra và chốt DEMO.RELEASE.CLOSE: sau23:59 xác minh khôi phục ca tạm qua API Test, kiểm lịch sáng07/12 và health/Portal; nếu helper thất bại, xử lý qua API hiện có, không SQL đổi trạng thái/xóa lịch sử. Cập nhật checklist và PROGRESS, không phát triển tính năng mới, không ghi DB chính.”

---

## Lịch sử chuẩn bị (các kết luận chờ ca dưới đây đã được cập nhật ở P1 phía trên)

## Cập nhật ca kiểm thử tối06/12 — READY, khôi phục đang chờ

Người dùng duyệt ca kiểm thử tạm đến23:59. Không tạo mã EVENING mới hoặc sửa validation/schema. Tạm cấu hình AFTERNOON590 thành **18:00–23:59**, chỉ tạo phân công ngày06/12. Lịch cũ14:00–18:00 giữ nguyên timestamps; lịch sáng07/12 cũng giữ nguyên.

- Backup mới trước thao tác: `D:/Nam_4/Project_1/SuncareDemoValidation/Rebuild03-20261206/release-evening-before-20261206T112959Z.bak`, COPY_ONLY/CHECKSUM/VERIFYONLY PASS. SHA256 `aa20035535f9b51a0725c94f52fb9545c80cf2e90290677afc70f271f55d9510`.
- Clone khôi phục từ backup mới: roundtrip SQL end23:59→18:00 và rollback mọi bảng khớp fingerprint PASS. Không bật TCP/dịch vụ mới cho clone; clone HTTP test BLOCKED vì TCP clone đang tắt. Không dùng SQL clone như bằng chứng API. Trên nguồn Test, roundtrip API thay đổi18:00–23:59→14:00–18:00 trước khi công bố lịch mới PASS, sau đó mới bật lại cấu hình tối.
- Lần đầu thêm14:00–23:59 bị409 STAFF_TIME_CONFLICT với Assignment7153 đã có hồ sơ. Không sửa/hủy7153; dùng lại đợt nháp3618 và điều chỉnh cấu hình tạm bắt đầu18:00 để nối tiếp giờ cũ. API giữ ETag/idempotency/cảnh báo xác nhận ca đã bắt đầu.
- **ONSITE:** Schedule3618 PUBLISHED / Assignment7194 ACTIVE, Staff4402 demo.doctor, Room5038; **LAB:** Schedule3619 / Assignment7195, Staff4404 demo.lab, Room5039. UTC11:00–16:59, giờ VN18:00–23:59. Cả hai in_shift=1 ở kiểm tra sau công bố.
- Service3048 DEMO_CLS/Room5039 hiện có, không tạo dịch vụ hay giá mới. API patient availability thấy ca hiện tại. Bây giờ có thể nghiệm thu hai luồng mới trong tối nay; các mục BLOCKED bởi ca bên dưới là snapshot trước cập nhật này. Chưa tự đánh hai luồng/bản in mới PASS chỉ từ công bố lịch.
- Helper chờ khôi phục đã khởi chạy PID31568; sau23:59:05 gọi API quản trị để đưa start/end về14:00–18:00. **Trạng thái WAITING, chưa xác minh khôi phục thành công.** Phân công tối tự hết hiệu lực theo ends_at dù status lịch sử còn ACTIVE; không có lịch tối cho ngày sau. Sau khi có Appointment/queue, catalog guard có thể chặn khôi phục sớm; không bypass hoặc xóa lịch sử.
- Cần giữ máy thức và backend Test18081 (PID16584 hiện tại) chạy đến sau23:59. Nếu máy/backend dừng hoặc PID đổi, helper có thể thất bại an toàn; kiểm `backend/target/release-evening.json`, `release-evening-restore.out.log`/`.err.log` và xử lý qua API đúng Test. Không tuyên bố tự phục hồi chắc chắn hoặc tự sửa SQL. Không tự dừng backend để package khi helper còn chờ.
- Không ghi DB chính, không migration/clock bypass/xóa dữ liệu. Chi tiết backend/target/release-evening-backup.json, release-evening-clone.json, release-evening.json, release-evening-restore-process.json. Mật khẩu tài khoản cũ không đổi.

**Bước tiếp theo duy nhất:** P1 nghiệm thu ngay hai luồng có/không CLS trong ca tối bằng CASH, demo.doctor/demo.lab/demo.patient và thu ngân; kiểm bản in, Complete/EMR. Sau kiểm thử, kiểm trạng thái tác vụ khôi phục và xác nhận cấu hình14:00–18:00 khi đã hết ca. Không coi cấu hình tạm là ca tối sản phẩm lâu dài.

---

Ngày:06/12/2026. Phạm vi đã duyệt: P0 chuẩn bị môi trường và lịch cho **07/12/2026,08:00–12:00 Asia/Saigon**. Chưa đánh dấu hoàn thành toàn sprint120 phút.

## Kết quả

| Hạng mục | Trạng thái | Bằng chứng/giới hạn |
| --- | --- | --- |
| DB_NAME và V30 | PASS | SuncareClinicMigrationTest, V30 success/checksum-993207388 |
| Môi trường đang chạy | PASS | Backend18081, Web5190, health200; các phiên JDBC Test đã đối chiếu |
| Backup trước ghi | PASS | Backup mới COPY_ONLY/CHECKSUM, VERIFYONLY trước login/lịch |
| Tài khoản/Portal | PASS | 6 tài khoản/7 phiên browser, Admin/doctor/2head/patient/LAB/cashier, không API/JS errors |
| Bác sĩ ngày demo | PASS | WorkSchedule3616 PUBLISHED, WorkAssignment7192 ACTIVE, demo.doctor/Room5038 |
| LAB ngày demo | PASS | WorkSchedule3617 PUBLISHED, WorkAssignment7193 ACTIVE, demo.lab/Room5039 |
| Tra cứu đặt khám | PASS | API bệnh nhân thấy ca07/12 của Staff4402, Specialty2033 |
| CLS được chuẩn bị | PASS | Service3048 tại Room5039, giá50000; phí khám100000; không tạo dịch vụ/giá mới |
| Hồ sơ cũ/EMR/ảnh/đơn | PASS | Browser demo.patient mở2 hồ sơ, kết quả/ảnh và đơn DR03RX00 |
| Hai luồng mới có/không CLS | BLOCKED | Chưa đến ca07/12; chưa tạo booking thử mới hoặc thao tác khám/LAB ngoài giờ |
| Bản in mới | BLOCKED | Chờ nghiệm thu hai luồng; không coi PDF lịch sử là kết quả thử mới |
| STT ngày/phòng API/UI | Chưa làm, P2 | Ngoài sprint; không V31, không tuyên bố số lưu bền |
| Không ảnh hưởng DB cũ | PASS trong phạm vi thao tác | Không gửi request8080/không ghi SuncareClinic; giữ nguyên cấu hình mặc định và mọi dữ liệu cũ |

Tối nay đọc Dashboard/EMR được; **chưa DEMO-READY đầy đủ cho thao tác khám/CLS mới**. Lịch ngày mai đã chuẩn bị, nhưng LAB vẫn kiểm ca thực tế khi accept/start. Không thay giờ ca, đồng hồ, FK, constraint hoặc validation để vượt blocker.

## Cấu hình chạy

- Web: **http://127.0.0.1:5190** → backend **http://127.0.0.1:18081** → SuncareClinicMigrationTest.
- Không dùng8080: backend đó kết nối SuncareClinic cũ. Không chạy mặc định `spring-boot:run` hoặc profile migrationtest (profile đó bật Flyway) để bắt đầu demo.
- Launcher riêng: `backend/scripts/Start-Demo.ps1`. Không sửa application.properties mặc định, không ảnh hưởng phiên DB chính đang chạy.
- Flyway/SQL init/bootstrap/carryover/expiry/SePay tắt trong lệnh backend demo; ưu tiên CASH. SQL Server, Java21/JDBC native auth và backend JAR hiện có là prerequisite.

Từ repository root, kiểm tra môi trường đang chạy:

```powershell
.\backend\scripts\Start-Demo.ps1 -Component Check
```

Nếu chưa chạy, mở hai terminal riêng (giữ terminal hoạt động):

```powershell
# Terminal1
.\backend\scripts\Start-Demo.ps1 -Component Backend
# Terminal2, sau khi backend UP
.\backend\scripts\Start-Demo.ps1 -Component Frontend
```

Launcher không dừng process đang chiếm cổng. Nếu5190 đã bận, giữ frontend sprint đã xác minh; hoặc tự đóng đúng frontend rồi dùng launcher để bảo đảm SUNCARE_API_TARGET=18081. Check xác minh command line backend và health, không thay thế SELECT DB_NAME trong nghiệm thu kết nối.

## Tài khoản cho ca07/12

| Vai trò | Login |
| --- | --- |
| Admin | demo.admin |
| Bác sĩ/Trưởng khoa khám | demo.doctor (chuyển Portal) |
| Trưởng khoa LAB | demo.labhead |
| Bệnh nhân | demo.patient |
| LAB thực hiện | **demo.lab** |
| Thu ngân | demo.rebuild.cashier01 |

Mật khẩu cũ giữ nguyên. Tài khoản mới có secret tại `%LOCALAPPDATA%/SuncareClinicDemo/rebuild03/clone-credentials.local.json`; không commit password vào hướng dẫn. demo.rebuild.lab01 vẫn tồn tại nhưng phân khoa hiện kết thúc trước ca07/12 nên không dùng cho ca mới; không tự mở rộng nhân sự để ép account đó chạy được.

## Thao tác đã làm và bảo toàn

- Backup: `D:/Nam_4/Project_1/SuncareDemoValidation/Rebuild03-20261206/release-p0-before-20261206T110824Z.bak`.
- SHA256: `e091a8da90350b997e80c1d6bc48e01a165c91cf4884fc0c49c0bb2104b40320`; VERIFYONLY PASS18:08:25 giờ VN.
- Chỉ thêm2 lịch/2 phân công qua POST API nghiệp vụ create/add/validate/publish, đúng role, ETag/Idempotency-Key. Không sửa lịch cũ, nhiệm kỳ, nhân sự, giá hoặc schema; không SQL cập nhật trạng thái. Schedule3616/3617 công bố18:09:09–18:09:10.
- Cohort cũ vẫn60 Appointment/60 Encounter; không seed lại hoặc tạo hồ sơ khám giả. Các login/logout phát sinh Account/AuthToken/audit theo hành vi ứng dụng hiện có.
- Helper chuẩn bị `backend/scripts/demo_rebuild/prepare_release_schedule.py` là one-off; từ chối khi đã có artifact lần chạy trước, không chạy lại để tạo trùng. Không rollback bằng xóa lịch cũ.
- Test browser dùng lại harness đã có qua bản sao ignored target; không mock response/dữ liệu. Có lỗi đường dẫn package trong bản sao test đầu tiên, đã sửa đường dẫn và chạy lại PASS, không sửa sản phẩm.

## Thời gian thực tế (giờ VN)

| Giai đoạn | Thời điểm/kết quả |
| --- | --- |
| Khảo sát trước duyệt |18:05:53–18:06:23, khoảng30 giây; xác minh DB/ca/health/Git |
| P0 kiểm tra điều kiện và backup |18:07–18:08:25, khoảng1–2 phút |
| P0 chuẩn bị lịch qua API |18:09:07–18:09:10, dưới1 phút,2 lịch PUBLISHED |
| P0 môi trường/browser/handoff |18:09–18:12:24, khoảng3 phút; launcher Check,7 phiên Portal, PowerShell parser, Python compile và diff-check PASS |
| P1 E2E/sửa lỗi |Chưa thực hiện, chờ ca07/12; không tính thời gian chờ qua đêm vào120 phút làm việc |
| Chốt release đầy đủ |Chưa thực hiện; phụ thuộc E2E/bản in mới |

### P1 preflight — 06/12/2026,18:13–18:14:19

- DB_NAME Test/health18081+5190 PASS. Assignment7192/7193 vẫn ACTIVE/PUBLISHED, bắt đầu07/12 08:00 giờ VN, hiện in_shift=0. Service3048/Room5039 active và ảnh nguồn có sẵn.
- Frontend `npm run lint` PASS; `npm run build` PASS, còn cảnh báo chunk lớn hơn500kB, không phải lỗi chặn demo. Không refactor để xử lý cảnh báo trong sprint.
- Backend Java21 `mvnw test` với datasource explicit Test, Flyway/sql.init/bootstrap/carryover/expiry/SePay tắt: **32 tests,0 failures/errors/skipped**, BUILD SUCCESS,23.219 giây. Đây là default suite, không thay bằng chứng SQL concurrency hoặc browser E2E mới.
- Không sửa runtime code, tạo booking, thu tiền hay gọi LAB ngoài giờ. Hai luồng mới và bản in mới vẫn BLOCKED chờ ca; không tuyên bố release hoàn chỉnh. Logs: `backend/target/release-p1-lint.log`, `release-p1-build.log`, `release-p1-backend-tests.log`.

P0 kết thúc18:12:24, khoảng5 phút thực hiện sau duyệt; khảo sát trước duyệt khoảng30 giây.367/368 đường dẫn đã thay đổi từ trước được giữ nguyên hash, chỉ PROGRESS được cập nhật có chủ đích; các launcher/helper/checklist là file mới. Không commit/push.

## Bước tiếp theo duy nhất

**P1 — nghiệm thu hai luồng mới trong ca07/12,08:00–12:00.** Điều kiện: backend/Web đúng Test, backup trước ghi còn phù hợp hoặc tạo mới, lịch/giá/quyền vẫn hợp lệ, ảnh CLS thật và template thuốc DEMO đã duyệt. Chạy không CLS và có Service3048 tại Room5039 bằng demo.lab, CASH, bản in, Complete/EMR. Chỉ sửa lỗi chặn; không nâng STT/SePay LIVE hoặc đổi giờ. Ngoài ca phải dừng phần accept/start và báo BLOCKED.
