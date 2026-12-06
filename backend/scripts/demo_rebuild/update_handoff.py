"""Publish evidence summaries only; no SQL connections."""
import json
from pathlib import Path


def update():
    first=Path('backend/target/demo-rebuild03-final-first.json').read_bytes()
    second=Path('backend/target/demo-rebuild03-final-replay.json').read_bytes()
    if first!=second:raise ValueError('STOP: final reports differ')
    r=json.loads(first)
    Path('docs/implementation/DEMO_DATABASE_REBUILD_MANIFEST.json').write_bytes(first)
    mapping='\n'.join('| '+str(i+1)+' | '+s['key']+' | '+s['start']+' | '+s['end']+' | '+s['sqlStatus']+' |'
                      for i,s in enumerate(r['scheduleMapping']))
    details=json.dumps({'delete':r['reset'],'sampleCreate':r['sqlSampleCreateCounts']},ensure_ascii=False,indent=2)
    section=f'''## DEMO.REBUILD.03 — 2026-12-06: SQL độc lập PASS; rebuild BLOCKED

Quyết định người dùng: **Giữ đúng 36 đợt và nguyên nhiệm kỳ cũ; báo BLOCKED phần rebuild, chỉ hoàn tất các kiểm thử độc lập.**
Không reset/rebuild/migration DB Test nguồn; không kết nối DB chính. Các mục REBUILD.02 bên dưới là snapshot cũ; phần này thay thế kết luận về writer và kiểm thử SQL.

- Writer lịch sử riêng đã triển khai và kiểm thử trên clone SQL2022 `localhost\\MSSQLSERVER01`, catalog `SuncareClinicMigrationTest`, có chặn DB_NAME/server/GUID trước DML. DB Test nguồn chỉ SELECT và backup COPY_ONLY/CHECKSUM.
- Giữ nguyên 36 đợt/9 nhóm tuần. 32 đợt đầu được kiểm thử SQL; 4 đợt 30/11–06/12 BLOCKED vì `WorkScheduleRepository.headCoversPeriod` yêu cầu **một nhiệm kỳ phủ trọn đợt**. Không gộp nhiệm kỳ, không sửa term cũ, không tách thành40 đợt. Phân khoa/nhiệm kỳ/giá bổ sung chỉ thử append trên clone rồi rollback.
- Mục tiêu model:30 bệnh nhân,60 Appointment/Encounter,30 CLS trên12 Encounter;38 COMPLETED,10 IN_PROGRESS,2 WAITING_CLS,10 PLANNED. 36 đợt/460 assignment chỉ là kế hoạch; toàn bộ60 lượt chưa nghiệm thu SQL.
- Manifest xóa chính xác: **284 dòng/25 bảng**. Tạo SQL đầy đủ: **chưa chốt**, do blocker. Mẫu độc lập thực tế: **{r['sqlSampleCreateRows']} dòng/{r['sqlSampleCreateTables']} bảng**,32 đợt/408 assignment,8 Encounter COMPLETED/24 CLS; tất cả dữ liệu nghiệp vụ rollback. Không dùng số dòng virtual model làm manifest INSERT cuối.
- Bảo toàn35 dòng nghiệp vụ P16/SePay theo reset.protectedRoots v? t?ng b?ng reset.tables; giữ toàn bộ AuditEvent cũ, PaymentEvent, schema/Flyway V30, danh mục thuốc/CLS/chỉ số/dịch vụ/giá/phòng/khoa, account/staff/role/permission/Admin/cấu hình. Hash64 bảng nguồn và schema khớp baseline REBUILD.02.
- PatientAllergy dùng nhánh `allergen_id=NULL`, `other_note`, severity UNKNOWN; không tạo danh mục dị ứng. Mẫu có30 history/30 allergy cho cohort; không sửa bệnh sử cũ. Rx/CBC/ảnh dùng lại dữ liệu DEMO đã duyệt; phải kiểm lại quyền tái dùng cohort trước source apply.
- SQL mẫu PASS: FK và receipt không mồ côi; giữ nguyên các dòng ngoài reset; hóa đơn/giá/allocation/tiền mặt3.360.000đ, công nợ0; kết quả PUBLISHED và review đúng version; điều kiện Complete và duty LAB. Không tạo giao dịch ngân hàng giả. Đây là kiểm thử writer lịch sử, chưa thay nghiệm thu API/browser.
- PASS rollback sau reset, giữa transaction, thiếu review, sai allocation, sửa STT; hash dữ liệu nghiệp vụ clone phục hồi. Replay trong transaction và receipt qua kết nối mới PASS. Bộ runner dùng attempt mới mỗi lần vì reservation VOID không được tái dùng.
- STT: đề xuất `backend/scripts/demo_rebuild/proposed_V31__daily_number_reservations.sql`, ngoài thư mục Flyway. DDL rollback và áp dụng clone PASS;24 request đồng thời unique1..24, replay ổn định, VOID không tái dùng, số tiếp25; LAB tách ngày/phòng, trigger khóa STT đã cấp. Reservation commit riêng nên rollback nghiệp vụ vẫn giữ số đã cấp. Chưa tích hợp booking API/UI, chưa áp dụng nguồn; không sửa V1–V30.
- Backup mới: `{r['backup']['path']}`; SHA256 `{r['backup']['sha256']}`. COPY_ONLY/CHECKSUM, VERIFYONLY và restore clone PASS. Clone giữ lại để xem; reservation/VOID kiểm thử còn trên clone. Rollback transaction nguồn là phương án đầu tiên khi chưa commit; sau commit muốn restore phải dừng writer/webhook, xác nhận đúng server/Test, kiểm backup và được duyệt riêng. Không có lệnh restore đè tự động.
- Dry-run cuối2 lần SELECT-only giống byte/hash: **`{r['manifestHash']}`**; parent baseline `{r['parentManifestHash']}`. Trạng thái `INDEPENDENT_SQL_PASS_FULL_REBUILD_BLOCKED`, `readyForSourceExecution=false`. Đây là manifest phạm vi xóa + bằng chứng mẫu, chưa phải manifest SQL tạo đầy đủ được phép thực thi.
-13 model tests PASS. Không sửa frontend/backend runtime nên không chạy lint/build/Maven/browser cho gói công cụ SQL này. Xem bằng chứng `backend/target/demo-rebuild03-*.json`; report đầy đủ nằm trong compact manifest đã cập nhật.

### Mapping36 đợt (ID là symbolic key, chưa INSERT nguồn)

| STT | Đợt/khoa | Từ | Đến | SQL |
| --- | --- | --- | --- | --- |
{mapping}

### Manifest xóa và INSERT mẫu SQL theo bảng

```json
{details}
```

### Việc tiếp theo duy nhất — DEMO.REBUILD.04

Lý do: chỉ thực thi sau khi gỡ xung đột36 đợt/nhiệm kỳ bằng quyết định nghiệp vụ mới và nghiệm thu writer đầy đủ trên clone. Hiện quyết định giữ nguyên cả hai đồng nghĩa chưa đủ điều kiện thực thi.

Điều kiện: có quyết định giải quyết head-term được duyệt (không bypass); manifest SQL đầy đủ60 lượt và hash2 lần; STT được duyệt/tích hợp/kiểm thử; duyệt template/capacity; recheck lịch theo giờ thật; freeze app/webhook Test; source hash không drift; backup mới VERIFYONLY; quyền reset rõ ràng. Hash thay đổi bất ngờ phải dừng. Không ghi DB chính.

Prompt: “DEMO.REBUILD.04 — thực thi reset/rebuild trên DB Test. Đọc PLAN/MANIFEST/PROGRESS; trước tiên xác nhận blocker head-term đã có quyết định được duyệt. Nếu vẫn giữ36 đợt và nguyên nhiệm kỳ như REBUILD.03 thì dừng BLOCKED, không ghi. Chỉ sau khi writer đầy đủ60 Encounter PASS trên clone, manifest/hash được duyệt, STT hoàn tất và backup/freeze/giờ thật hợp lệ, mới thực thi trong transaction trên SuncareClinicMigrationTest. Bảo toàn AuditEvent/35 dòng P16-SePay/catalog/account/config, không tạo giao dịch ngân hàng giả; kiểm invariants và EMR, báo từng PASS/FAIL/BLOCKED, cập nhật PROGRESS; dừng chờ duyệt.”

---

'''
    p=Path('docs/implementation/DEMO_DATABASE_REBUILD_PLAN.md')
    old=p.read_text(encoding='utf-8')
    if old.startswith('## DEMO.REBUILD.03 —'):old=old.split('\n---\n\n',1)[1]
    p.write_text(section+old,encoding='utf-8')
    p=Path('docs/implementation/PROGRESS.md')
    note=f'''## DEMO.REBUILD.03 — 2026-12-06 — INDEPENDENT SQL PASS / FULL REBUILD BLOCKED

- Theo quyết định người dùng giữ36 đợt và nguyên nhiệm kỳ: không thực thi rebuild đầy đủ.4 đợt30/11–06/12 không có một nhiệm kỳ phủ trọn; không bypass hoặc đổi lịch/term.
- Writer clone-only, backup/restore SQL2022, DDL V31 đề xuất, SQL FK/money/review/rollback/idempotency và24-request STT concurrency đã kiểm chứng.13 model tests PASS. Nguồn64 bảng/schema không đổi; không reset Test, không ghi DB chính.
- Xóa dự kiến284 dòng/25 bảng. Mẫu SQL rollback {r['sqlSampleCreateRows']} dòng/{r['sqlSampleCreateTables']} bảng (8 Encounter/24 CLS/32 đợt); tổng tạo đầy đủ60 Encounter chưa được chốt. Giữ35 P16/SePay và toàn bộ AuditEvent/cấu hình/danh mục/tài khoản.
- Dry-run2 lần khớp `{r['manifestHash']}`. V31 ngoài Flyway chỉ trên clone, chưa tích hợp booking; không tuyên bố source ready. Chi tiết/mapping/backup/count từng bảng ở DEMO_DATABASE_REBUILD_PLAN.md và MANIFEST.json.
- Tiếp theo duy nhất: DEMO.REBUILD.04, chỉ sau quyết định giải quyết head-term và toàn bộ điều kiện thực thi nêu trong PLAN; hiện vẫn BLOCKED. Dừng chờ duyệt.

---

'''
    old=p.read_text(encoding='utf-8')
    if old.startswith('## DEMO.REBUILD.03 —'):old=old.split('\n---\n\n',1)[1]
    p.write_text(note+old,encoding='utf-8')


if __name__=='__main__':update()
