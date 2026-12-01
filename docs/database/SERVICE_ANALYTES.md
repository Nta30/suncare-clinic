# Danh mục chỉ số CLS — P27.a/P27.b

Nguồn danh mục: bản thiết kế P27.a được chủ dự án duyệt ngày 2026-11-28.
Quyết định bổ sung cùng ngày: seed đủ các dòng đã trình bày; dòng ĐK và cả hai
phương án protein niệu chưa chốt để `is_active=0`, các dòng cơ bản để `is_active=1`.

## Phạm vi và dữ liệu

- V24 chỉ thêm `ServiceAnalyte.value_type varchar(16) NOT NULL`, không default;
  CHECK nhận đúng `NUMERIC` hoặc `TEXT`. Không suy kiểu cho danh mục cũ ngoài dự kiến;
  migration dừng nếu ServiceAnalyte chưa trống trước lần áp dụng đầu tiên.
- Manifest đầy đủ nằm trong `backend/scripts/Seed-ServiceAnalytes.sql`:72 dòng,
  23 dịch vụ LAB,52 NUMERIC/20 TEXT,55 hoạt động/17 chưa hoạt động.
-9 dịch vụ IMAGING không sinh ServiceAnalyte; dùng ResultVersion.description/conclusion.
- Tên, đơn vị, mã và thứ tự theo bản được duyệt, không tạo thêm Service/phòng/lượt khám.
  Đơn vị không có lưu NULL. Mọi reference_text được seed NULL; không lưu chữ CXN
  thành khoảng tham chiếu, không bổ sung ngưỡng hoặc cờ bất thường.
- Cấu hình CTM cơ bản dùng công thức bạch cầu5 thành phần như bản duyệt.
  Các chỉ số mở rộng chỉ bật khi labo xác nhận; không tính hoặc chuyển đổi kết quả tự động.
- Protein niệu có2 định nghĩa khác nhau (nồng độ g/L và lượng g/24h), đều chưa hoạt động;
  không tự chọn loại mẫu. Nếu bật cả hai sau này, cần xác nhận thứ tự hiển thị riêng.
- Nước tiểu cơ bản12 dòng hóa lý; kết quả bán định lượng/định tính là TEXT.
  Soi cặn theo mô tả/khoảng đếm là TEXT; nếu labo báo số đếm máy thì phải xác nhận
  lại kiểu nhập và đơn vị trước khi bật.

17 dòng chờ xác nhận:

| Dịch vụ | Mã chỉ số chưa hoạt động |
|---|---|
| CLS-CTM | RDW_SD, PDW, PLT_PCT |
| CLS-APTT | APTT_RATIO |
| CLS-PT | PT_ACTIVITY |
| CLS-MAU-LANG | ESR_2H |
| CLS-PROTEIN-NIEU | U_PROTEIN_CONC, U_PROTEIN_24H |
| CLS-NUOC-TIEU | U_RBC_MICRO, U_WBC_MICRO, U_SQUAMOUS, U_RENAL_TRANS, U_CASTS, U_CRYSTALS, U_BACTERIA, U_YEAST, U_ASC |

## Cách áp dụng và kiểm chứng

Chạy từ `backend/`, Java21 và JDBC native authentication DLL trong PATH.
Chỉ chạy Flyway vào database được chỉ định; không reset/clean/repair và không sửa V1–V23.
Kiểm thử database thử trước; việc ghi database chính cần nằm trong phạm vi đã được chủ dự án cho phép.
Server phát triển thường ngày dùng profile thường với Flyway tắt. Kiểm tra server/IDE
đang chạy trước khi biên dịch migration mới. Từ P27.c, profile thường và
`migrationmain` đều mặc định `spring.flyway.enabled=false`. Bật migration phải có
chủ đích bằng `--spring.flyway.enabled=true` cho đúng database sau khi kiểm DB thử.
Không giữ cờ bật này trong IDE/server thường ngày: devtools có thể tự restart khi
Maven cập nhật classpath. V24 đã áp dụng không được sửa/rollback/repair.

```powershell
# Áp dụng V24 và kiểm seed trên DB thử; các write probe chỉ chạy ở DB thử và rollback.
.\mvnw.cmd '-Dtest=ServiceAnalyteConfigurationIT' '-DargLine=-Xmx512m' test -q

# Sau khi DB thử đạt, áp dụng V24 và seed có chủ đích vào DB phát triển chính.
# Chỉ chọn2 method này; không chạy các write probe trên DB chính.
.\mvnw.cmd '-Dtest=ServiceAnalyteConfigurationIT#migrateValueTypeWithoutChangingBusinessData+seedApprovedCatalogAndReplayWithoutChangingRows' '-Dsuncare.analytes.database=SuncareClinic' '-DargLine=-Xmx512m' test -q

# Seed lại sau khi V24 đã có; database bắt buộc ghi rõ.
.\scripts\Import-ServiceAnalytes.ps1 -Database SuncareClinicMigrationTest
```

Seed có transaction/application lock, dùng ID Service tra bằng code; dịch vụ thiếu,
khác loại hoặc ngừng hoạt động thì dừng. Cùng mã trong dịch vụ nhưng khác định nghĩa
thì báo lỗi, không ghi đè. Chỉ INSERT dòng thiếu; chạy lại không đổi ID/rowversion.
Trạng thái hoạt động và khoảng tham chiếu đã được xác nhận về sau cũng không bị seed ghi đè.
Unique(service_id,code) hiện có vẫn giữ nguyên. Không thêm API/UI trong P27.b.

`backend/scripts/Verify-ServiceAnalytes.sql` là truy vấn chỉ đọc cho tổng kiểm chứng
và thống kê theo từng dịch vụ. Kết quả thực tế, thời điểm chạy và bàn giao chỉ ghi ở
`docs/implementation/PROGRESS.md`.
