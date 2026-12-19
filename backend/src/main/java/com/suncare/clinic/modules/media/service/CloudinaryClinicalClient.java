package com.suncare.clinic.modules.media.service;

import com.suncare.clinic.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class CloudinaryClinicalClient {
    private final String cloud, key, secret;
    private final RestClient client;

    public CloudinaryClinicalClient(@Value("${CLOUDINARY_CLOUD_NAME:}") String cloud,
            @Value("${CLOUDINARY_API_KEY:}") String key, @Value("${CLOUDINARY_API_SECRET:}") String secret) {
        this.cloud = cloud.strip(); this.key = key.strip(); this.secret = secret.strip();
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(20));
        client = RestClient.builder().baseUrl("https://api.cloudinary.com").requestFactory(factory).build();
    }

    public boolean available() { return cloud.matches("[A-Za-z0-9_-]+") && !key.isBlank() && !secret.isBlank(); }

    public void requireAvailable() {
        if (!available()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CLINICAL_STORAGE_UNAVAILABLE",
                "Cloudinary cho ảnh kết quả chưa được cấu hình.");
    }

    public String newId() { return "suncare-clinical-" + UUID.randomUUID(); }

    public Asset upload(String id, ClinicalImageValidator.Image image) {
        requireAvailable(); requireId(id);
        var parameters = parameters();
        parameters.put("public_id", id);
        parameters.put("type", "authenticated");
        parameters.put("overwrite", "false");
        var parts = signedParts(parameters);
        parts.add("file", new ByteArrayResource(image.bytes()) {
            @Override public String getFilename() { return "clinical." + image.format(); }
        });
        try {
            var response = post("upload", parts);
            if (response == null || !id.equals(response.path("public_id").asText())
                    || !"authenticated".equals(response.path("type").asText())
                    || !"image".equals(response.path("resource_type").asText())
                    || !image.format().equals(response.path("format").asText())
                    || response.path("bytes").asLong() != image.bytes().length) throw unavailable();
            String url = response.path("secure_url").asText();
            var uri = URI.create(url);
            if (!"https".equals(uri.getScheme()) || !"res.cloudinary.com".equals(uri.getHost())
                    || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getQuery() != null || uri.getFragment() != null
                    || !uri.getPath().startsWith("/" + cloud + "/image/authenticated/") || url.length() > 2048) throw unavailable();
            return new Asset(id, url);
        } catch (RuntimeException failure) { throw unavailable(); }
    }

    // Only the backend sees this short-lived signed download URL, never the browser.
    public byte[] read(String id, String format, long maxBytes) {
        requireAvailable(); requireId(id);
        if (!java.util.Set.of("jpg", "png").contains(format)) throw unavailable();
        var parameters = parameters();
        parameters.put("public_id", id);
        parameters.put("format", format);
        parameters.put("type", "authenticated");
        parameters.put("expires_at", String.valueOf(Instant.now().getEpochSecond() + 60));
        String signature = signature(parameters);
        try {
            return client.get().uri(builder -> {
                builder.path("/v1_1/{cloud}/image/download");
                parameters.forEach(builder::queryParam);
                builder.queryParam("api_key", key).queryParam("signature", signature);
                return builder.build(cloud);
            }).exchange((request, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) throw unavailable();
                byte[] bytes = response.getBody().readNBytes((int) maxBytes + 1);
                if (bytes.length == 0 || bytes.length > maxBytes) throw unavailable();
                return bytes;
            });
        } catch (RuntimeException failure) { throw unavailable(); }
    }

    public void destroy(String id) {
        requireAvailable(); requireId(id);
        var parameters = parameters();
        parameters.put("public_id", id);
        parameters.put("type", "authenticated");
        parameters.put("invalidate", "true");
        try {
            var response = post("destroy", signedParts(parameters));
            if (response == null || !java.util.Set.of("ok", "not found").contains(response.path("result").asText())) throw unavailable();
        } catch (RuntimeException failure) { throw unavailable(); }
    }

    private JsonNode post(String action, LinkedMultiValueMap<String, Object> parts) {
        return client.post().uri("/v1_1/{cloud}/image/{action}", cloud, action)
                .contentType(MediaType.MULTIPART_FORM_DATA).body(parts).retrieve().body(JsonNode.class);
    }

    private TreeMap<String, String> parameters() {
        var parameters = new TreeMap<String, String>();
        parameters.put("timestamp", String.valueOf(Instant.now().getEpochSecond()));
        return parameters;
    }

    private LinkedMultiValueMap<String, Object> signedParts(Map<String, String> parameters) {
        var parts = new LinkedMultiValueMap<String, Object>();
        parameters.forEach(parts::add);
        parts.add("api_key", key);
        parts.add("signature", signature(parameters));
        return parts;
    }

    private String signature(Map<String, String> parameters) {
        String text = new TreeMap<>(parameters).entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining("&"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((text + secret).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) { throw new IllegalStateException("Cannot sign Cloudinary request"); }
    }

    private void requireId(String id) {
        if (id == null || !id.matches("suncare-clinical-[0-9a-f-]{36}")) throw unavailable();
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "CLINICAL_STORAGE_FAILED", "Không xử lý được ảnh trên Cloudinary. Hãy tải lại hoặc thử lại yêu cầu.");
    }

    public record Asset(String publicId, String url) { }
}
