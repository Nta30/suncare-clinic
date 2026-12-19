package com.suncare.clinic.modules.account;

import com.suncare.clinic.modules.account.repository.AccountAuthRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {"server.port=8081",
        "spring.flyway.enabled=false", "spring.sql.init.mode=never", "suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false", "suncare.clinical.expiry-enabled=false"})
@ActiveProfiles("migrationtest")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChangePasswordIT {
    private static final String OLD = "change-test-password-123";
    private static final String NEW = "changed-test-password-456";
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoSpyBean AccountAuthRepository repository;
    private MockMvc mvc;
    private final List<Fixture> accounts = new ArrayList<>();
    private record Fixture(long id, long personId, String login, String role) {}

    @BeforeEach void setup() {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String prefix = "cp" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        String hash = new BCryptPasswordEncoder().encode(OLD);
        for (String role : List.of("SYSTEM_ADMIN", "DEPARTMENT_HEAD", "DOCTOR", "CASHIER", "LAB_STAFF", "PATIENT")) {
            boolean patient = role.equals("PATIENT");
            long person = db.queryForObject("INSERT dbo." + (patient ? "Patient" : "Staff")
                    + "(code,full_name,sex,is_active) OUTPUT INSERTED.id VALUES (?,N'Change password fixture','UNKNOWN',1)",
                    Long.class, prefix + role);
            String login = prefix + role.toLowerCase(Locale.ROOT);
            long id = db.queryForObject("INSERT dbo.[Account](login_name,password_hash,account_type,"
                    + (patient ? "patient_id" : "staff_id") + ",status) OUTPUT INSERTED.id VALUES (?,?,?,?,'ACTIVE')",
                    Long.class, login, hash, patient ? "PATIENT" : "STAFF", person);
            accounts.add(new Fixture(id, person, login, role));
            db.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code=?", id, role);
            if (role.equals("DEPARTMENT_HEAD")) db.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='DOCTOR'", id);
        }
    }

    @AfterEach void cleanup() {
        reset(repository);
        for (var f : accounts) {
            db.update("DELETE dbo.AuditEvent WHERE actor_id=?", f.id());
            db.update("DELETE dbo.AuthToken WHERE account_id=?", f.id());
            db.update("DELETE dbo.AccountRole WHERE account_id=?", f.id());
            db.update("DELETE dbo.[Account] WHERE id=?", f.id());
            db.update("DELETE dbo." + (f.role().equals("PATIENT") ? "Patient" : "Staff") + " WHERE id=?", f.personId());
        }
        accounts.clear();
    }

    private String login(Fixture f, String password) throws Exception {
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("loginName", f.login(), "password", password))))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }
    private org.springframework.test.web.servlet.ResultActions change(String token, String current, String next, String confirm) throws Exception {
        return mvc.perform(post("/api/auth/change-password").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "currentPassword", current, "newPassword", next, "confirmPassword", confirm))));
    }
    private void tokenStatus(String token, int expected) throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().is(expected));
    }

    @Test void allSixRolesChangeOwnPasswordRevokeEveryOldTokenAndKeepOtherAccounts() throws Exception {
        for (var f : accounts) {
            String token = login(f, OLD), second = login(f, OLD);
            change(token, OLD, NEW, NEW).andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));
            tokenStatus(token, 401); tokenStatus(second, 401);
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("loginName", f.login(), "password", OLD))))
                    .andExpect(status().isUnauthorized());
            tokenStatus(login(f, NEW), 200);
            String hash = db.queryForObject("SELECT password_hash FROM dbo.[Account] WHERE id=?", String.class, f.id());
            assertTrue(hash.startsWith("$2")); assertTrue(new BCryptPasswordEncoder().matches(NEW, hash));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=? AND action='ACCOUNT_PASSWORD_CHANGED'", Integer.class, f.id()));
        }
        assertEquals("ChangePasswordRequest[REDACTED]", new com.suncare.clinic.modules.account.dto.ChangePasswordRequest(OLD, NEW, NEW).toString());
    }

    @Test void rejectsInvalidInputWithoutChangingCredentialsOrRevokingSessions() throws Exception {
        var f = accounts.getFirst(); var patient = accounts.getLast();
        String token = login(f, OLD), other = login(patient, OLD);
        change(token, "wrong-password", NEW, NEW).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
        change(token, "é".repeat(60), NEW, NEW).andExpect(status().isBadRequest());
        change(token, OLD, NEW, "mismatched-password").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_CONFIRMATION_MISMATCH"));
        change(token, OLD, "12345678", "12345678").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_POLICY"));
        change(token, OLD, "é".repeat(37), "é".repeat(37)).andExpect(status().isBadRequest());
        change(token, OLD, "a".repeat(73), "a".repeat(73)).andExpect(status().isBadRequest());
        change(token, OLD, OLD, OLD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_REUSED"));
        change(token, "", NEW, NEW).andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/change-password").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "currentPassword", OLD, "newPassword", NEW, "confirmPassword", NEW, "accountId", patient.id()))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/change-password").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        tokenStatus(token, 200); tokenStatus(other, 200);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=?", Integer.class, f.id()));
        // Patient keeps the existing eight-character minimum, independent of staff rules.
        change(other, OLD, "abcdefgh", "abcdefgh").andExpect(status().isNoContent());
        tokenStatus(token, 200); tokenStatus(login(patient, "abcdefgh"), 200);
        db.update("UPDATE dbo.[Account] SET status='LOCKED' WHERE id=?", f.id());
        change(token, OLD, NEW, NEW).andExpect(status().isUnauthorized());
    }

    @Test void rollbackRestoresHashAndAllTokensIfAuditFails() throws Exception {
        var f = accounts.getFirst(); String token = login(f, OLD), second = login(f, OLD);
        String before = db.queryForObject("SELECT password_hash FROM dbo.[Account] WHERE id=?", String.class, f.id());
        doThrow(new IllegalStateException("Synthetic audit failure")).when(repository).auditPasswordChange(f.id());
        assertThrows(Exception.class, () -> change(token, OLD, NEW, NEW));
        assertEquals(before, db.queryForObject("SELECT password_hash FROM dbo.[Account] WHERE id=?", String.class, f.id()));
        tokenStatus(token, 200); tokenStatus(second, 200);
    }

    @Test void concurrentChangesAllowOnlyOneAndRevokeTheOtherSession() throws Exception {
        var f = accounts.getFirst(); String first = login(f, OLD), second = login(f, OLD);
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> a = () -> { gate.await(); return change(first, OLD, NEW, NEW).andReturn().getResponse().getStatus(); };
            Callable<Integer> b = () -> { gate.await(); return change(second, OLD, NEW + "b", NEW + "b").andReturn().getResponse().getStatus(); };
            var fa = pool.submit(a); var fb = pool.submit(b); gate.countDown();
            var results = new ArrayList<>(List.of(fa.get(30, TimeUnit.SECONDS), fb.get(30, TimeUnit.SECONDS)));
            Collections.sort(results); assertEquals(List.of(204, 401), results);
            tokenStatus(first, 401); tokenStatus(second, 401);
        }
    }

    @Test void loginHoldingAccountLockCannotEscapeSubsequentRevocation() throws Exception {
        var f = accounts.getFirst(); String token = login(f, OLD);
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        doAnswer(call -> { entered.countDown(); assertTrue(release.await(15, TimeUnit.SECONDS)); return call.callRealMethod(); })
                .when(repository).createToken(any(UUID.class), eq(f.id()), any(java.time.Instant.class));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var loggingIn = pool.submit(() -> login(f, OLD));
            assertTrue(entered.await(15, TimeUnit.SECONDS));
            var changing = pool.submit(() -> change(token, OLD, NEW, NEW).andReturn().getResponse().getStatus());
            release.countDown();
            String racedToken = loggingIn.get(30, TimeUnit.SECONDS);
            assertEquals(204, changing.get(30, TimeUnit.SECONDS)); tokenStatus(racedToken, 401); tokenStatus(token, 401);
        } finally { release.countDown(); }
    }

    @Test @EnabledIfSystemProperty(named = "suncare.browser", matches = "true")
    void browserAllSixPortals() throws Exception {
        var builder = new ProcessBuilder("node", Path.of("../frontend/tests/change-password.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST", Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("CHANGE_PASSWORD_FIXTURE", json.writeValueAsString(Map.of("url", "http://127.0.0.1:5186", "accounts", accounts, "oldPassword", OLD, "newPassword", NEW)));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/change-password-browser.log").toFile());
        var process = builder.start(); boolean done = process.waitFor(180, TimeUnit.SECONDS);
        if (!done) process.destroyForcibly();
        assertTrue(done, "Browser timeout"); assertEquals(0, process.exitValue(), "See target/change-password-browser.log");
    }
}
