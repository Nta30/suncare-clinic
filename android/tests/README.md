# Android — kiểm thử API trực tiếp

`OnsiteRealApiTest` là instrumentation test tùy chọn. Mặc định test được skip;
không chạy nó với dữ liệu hoặc tài khoản thật. Test dùng `ApiClient`, DTO và HTTP
thật từ emulator; chỉ phần CASH chuẩn bị điều kiện hoàn tất gọi API thu ngân bằng
OkHttp trong test, không bổ sung chức năng thu tiền cho app.

Điều kiện:

- Java 21, `JAVA_HOME`, `ANDROID_HOME`, SQL Server native authentication.
- Database độc lập `SuncareClinicMigrationTest`, schema tương thích source hiện hành.
  Bộ chạy không migrate; Flyway/sql.init/bootstrap/job đều tắt.
- Backend `target/classes` và `target/test-classes` đã compile đúng source hiện hành.
  Bộ chạy tái sử dụng `OnsiteAppointmentBookingIT` để tạo/dọn dữ liệu giả, không gọi
  các test lịch sử online/refund của class đó. Các repository spy vẫn gọi phương thức
  thật; không stub kết quả nghiệp vụ hoặc provider.
- Emulator thử đã boot và cổng host 8081 chưa bị chiếm.
- Từ `android/`, chạy `gradlew.bat :app:assembleDebug` trước.

Chạy từ `android/` (đường dẫn DLL JDBC theo máy):

```powershell
.\tests\run-onsite-real-api.ps1 -JdbcNativeDirectory 'D:\path\to\jdbc-auth' -EmulatorSerial emulator-5554
```

Runner khởi động Spring Boot ở 8081 với URL DB thử cố định, kiểm tra `DB_NAME()`
trước ghi dữ liệu, chuyển tiếp **cổng emulator 8080 tới host 8081**. Nó không dừng
instance host 8080. Thông tin giả đi qua stdin vào tệp riêng của app, không ghi token
vào tham số Gradle. `finally` xóa tệp/forward, gọi cleanup fixture và so hash tất cả
bảng, gồm Flyway history; không reseed identity. Đóng Spring context sau chạy.
Runner không tự bật/tắt emulator; người chạy quản lý emulator thử của mình.

Xem `build/r06b1-connected.log`, `build/r06b1-harness.log`,
`build/r06b1-data-before.txt`, `build/r06b1-data-after.txt` và XML/HTML trong
`app/build/outputs/androidTest-results`, `app/build/reports/androidTests`.
Nếu bị ngắt cưỡng bức, kiểm tra/dọn fixture có prefix riêng được sinh trong test
và bỏ adb reverse trên đúng emulator trước khi thử tiếp; không reset DB.

Phạm vi chứng minh: tìm/đặt trực tiếp và retry, triệu chứng, list/detail/timetable,
phân quyền bệnh nhân/bác sĩ, snapshot bắt đầu khám, FINAL, hóa đơn, CASH retry,
chặn hoàn tất khi thiếu điều kiện, hoàn tất/retry và cập nhật lịch. Compose hiển thị
chi tiết triệu chứng và lịch công bố bằng DTO nhận từ HTTP. Đây không phải thao tác
toàn bộ app bằng tay, không nghiệm thu toàn bộ A04–A13, CLS/đơn thuốc đầy đủ,
Cloudinary, nhiều kích thước màn hình, máy thật hoặc MoMo Sandbox.
