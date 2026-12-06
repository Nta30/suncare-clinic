package com.suncare.clinic.modules.scheduling;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import java.util.Base64;
import java.util.UUID;

/** Adds explicit new command headers for legacy regression fixtures, never for raw contract tests. */
public final class SchedulingRequestDefaults {
    private SchedulingRequestDefaults() { }
    public static RequestPostProcessor commands(JdbcTemplate jdbc) {
        return request -> {
            if (!request.getRequestURI().startsWith("/api/head/schedules") || "GET".equals(request.getMethod()) || request.getHeader("X-P14-Raw")!=null) return request;
            if (request.getHeader("Idempotency-Key")==null) request.addHeader("Idempotency-Key",UUID.randomUUID().toString());
            var matcher=java.util.regex.Pattern.compile("/api/head/schedules/(\\d+)(?:/.*)?").matcher(request.getRequestURI());
            if (matcher.matches() && request.getHeader("If-Match")==null) {
                var values=jdbc.query("SELECT version FROM dbo.WorkSchedule WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),Long.parseLong(matcher.group(1)));
                if (!values.isEmpty()) request.addHeader("If-Match","\""+values.getFirst()+"\"");
            }
            if ("DELETE".equals(request.getMethod()) && request.getParameter("reason")==null) request.addParameter("reason","Regression fixture removal");
            return request;
        };
    }
}
