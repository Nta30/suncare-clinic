package com.suncare.clinic.modules.appointment;

import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestContextManager;

/** Runs the existing disposable SQL fixture around real emulator HTTP tests. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "server.port=8081", "spring.flyway.enabled=false", "spring.sql.init.mode=never",
        "suncare.billing.facility-name=Android Test Clinic", "suncare.billing.facility-address=Fictional Android test address",
        "suncare.bootstrap.admin.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.clinical.expiry-enabled=false"})
public class AndroidOnsiteFixture extends OnsiteAppointmentBookingIT {
    private Object field(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(this);
    }

    private Object invoke(String name) throws Exception {
        var method = OnsiteAppointmentBookingIT.class.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(this);
    }

    private static Map<String, String> snapshot(JdbcTemplate db) throws Exception {
        if (!"SuncareClinicMigrationTest".equals(db.queryForObject("SELECT DB_NAME()", String.class)))
            throw new IllegalStateException("Only the independent migration test database is allowed");
        var result = new TreeMap<String, String>();
        for (String table : db.queryForList("SELECT name FROM sys.tables WHERE name <> 'sysdiagrams' ORDER BY name", String.class)) {
            var keys = db.queryForList("""
                    SELECT c.name FROM sys.indexes i
                    JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
                    JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
                    WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY ic.key_ordinal
                    """, String.class, "dbo." + table);
            if (keys.isEmpty()) throw new IllegalStateException("Snapshot requires a primary key: " + table);
            String order = String.join(",", keys.stream().map(k -> "[" + k.replace("]", "]]") + "]").toList());
            String json = String.join("", db.queryForList("SELECT * FROM dbo.[" + table.replace("]", "]]")
                    + "] ORDER BY " + order + " FOR JSON PATH, INCLUDE_NULL_VALUES", String.class));
            result.put(table, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }
        return result;
    }

    private static void command(List<String> args, byte[] input, Path log) throws Exception {
        var builder = new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile());
        var process = builder.start();
        try (var stream = process.getOutputStream()) { if (input != null) stream.write(input); }
        if (!process.waitFor(Duration.ofMinutes(12).toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Command timed out; see " + log);
        }
        if (process.exitValue() != 0) throw new IllegalStateException("Command failed; see " + log);
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of("build").toAbsolutePath();
        Files.createDirectories(out);
        String adb = Path.of(System.getenv("ANDROID_HOME"), "platform-tools", "adb.exe").toString();
        String serial = System.getenv().getOrDefault("SUNCARE_TEST_EMULATOR", "emulator-5554");
        var instance = new AndroidOnsiteFixture();
        var manager = new TestContextManager(AndroidOnsiteFixture.class);
        manager.beforeTestClass();
        try {
            manager.prepareTestInstance(instance);
            var db = manager.getTestContext().getApplicationContext().getBean(JdbcTemplate.class);
            var before = snapshot(db);
            Files.writeString(out.resolve("r06b1-data-before.txt"), before.toString());
            try {
                instance.invoke("setUp");
                instance.invoke("cashierToken"); // Second doctor receives CASHIER only in this fake fixture.
                String prefix = instance.field("prefix").toString().toLowerCase(Locale.ROOT);
                var payload = new LinkedHashMap<String, Object>();
                payload.put("patientLogin", "p16.patient.one." + prefix);
                payload.put("otherPatientLogin", "p16.patient.two." + prefix);
                payload.put("doctorLogin", "p16.doctor.a." + prefix);
                payload.put("otherDoctorLogin", "p16.doctor.b." + prefix);
                payload.put("password", "p16-test-password-123");
                payload.put("keyPrefix", instance.field("prefix"));
                for (String field : List.of("specialtyId", "shiftId", "doctorOneId", "diagnosisConceptId"))
                    payload.put(field, instance.field(field));
                payload.put("date", instance.field("workDate").toString());
                var json = new tools.jackson.databind.ObjectMapper().writeValueAsBytes(payload);
                command(List.of(adb, "-s", serial, "reverse", "tcp:8080", "tcp:8081"), null, out.resolve("r06b1-reverse.log"));
                command(List.of(adb, "-s", serial, "install", "-r", "app/build/outputs/apk/debug/app-debug.apk"), null, out.resolve("r06b1-install.log"));
                // Feed fake credentials through stdin to app-private storage, never command arguments/logs.
                command(List.of(adb, "-s", serial, "shell", "run-as", "com.example.suncareclinic", "sh", "-c",
                        "'mkdir -p files; cat > files/r06b1-fixture.json'"), json, out.resolve("r06b1-fixture-copy.log"));
                command(List.of("cmd.exe", "/c", "gradlew.bat", ":app:connectedDebugAndroidTest",
                        "-Pandroid.testInstrumentationRunnerArguments.class=com.example.suncareclinic.OnsiteRealApiTest",
                        "-Pandroid.testInstrumentationRunnerArguments.suncareRealApi=true", "--console=plain"),
                        null, out.resolve("r06b1-connected.log"));
            } finally {
                try {
                    // Gradle may already have uninstalled the app after instrumentation.
                    command(List.of(adb, "-s", serial, "shell",
                            "if run-as com.example.suncareclinic test -e files/r06b1-fixture.json 2>/dev/null; then run-as com.example.suncareclinic rm -f files/r06b1-fixture.json; fi"),
                            null, out.resolve("r06b1-fixture-remove.log"));
                    command(List.of(adb, "-s", serial, "reverse", "--remove", "tcp:8080"), null, out.resolve("r06b1-reverse-remove.log"));
                } finally { instance.invoke("cleanUp"); }
                var after = snapshot(db);
                Files.writeString(out.resolve("r06b1-data-after.txt"), after.toString());
                if (!before.equals(after)) throw new IllegalStateException("Fixture cleanup changed stored data; compare snapshots");
                System.out.println("SQL data snapshots identical: " + before.size() + " tables (including Flyway history)");
            }
        } finally { manager.afterTestClass(); }
    }
}
