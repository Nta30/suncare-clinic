package com.suncare.clinic.modules.media.service;

import com.suncare.clinic.common.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

@Component
public class CloudinaryAvatarClient {
    private static final Logger LOG = LoggerFactory.getLogger(CloudinaryAvatarClient.class);
    private static final String PREFIX = "suncare-avatar-";
    private final RestClient client;
    private final String cloud;
    private final String key;
    private final String secret;

    public CloudinaryAvatarClient(@Value("${CLOUDINARY_CLOUD_NAME:}") String cloud,
                                  @Value("${CLOUDINARY_API_KEY:}") String key,
                                  @Value("${CLOUDINARY_API_SECRET:}") String secret) {
        this.cloud = cloud;
        this.key = key;
        this.secret = secret;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(20));
        client = RestClient.builder().baseUrl("https://api.cloudinary.com").requestFactory(factory).build();
    }

    public Asset upload(byte[] contents, String extension) {
        if (!cloud.matches("[A-Za-z0-9_-]+") || key.isBlank() || secret.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AVATAR_STORAGE_UNAVAILABLE",
                    "Dịch vụ ảnh đại diện chưa được cấu hình.");
        }
        String id = PREFIX + UUID.randomUUID();
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", new ByteArrayResource(contents) {
            @Override public String getFilename() { return "avatar." + extension; }
        });
        parts.add("public_id", id);
        parts.add("overwrite", "false");
        try {
            JsonNode response = post("upload", parts);
            if (response == null || !id.equals(response.path("public_id").asText())
                    || !"image".equals(response.path("resource_type").asText())) throw uploadFailed();
            String url = response.path("secure_url").asText();
            URI uri = URI.create(url);
            if (!"https".equals(uri.getScheme()) || !"res.cloudinary.com".equals(uri.getHost())
                    || uri.getUserInfo() != null || !uri.getPath().startsWith("/" + cloud + "/image/upload/")
                    || uri.getQuery() != null || uri.getFragment() != null || url.length() > 2048) throw uploadFailed();
            return new Asset(id, url);
        } catch (RestClientException | IllegalArgumentException | ApiException e) {
            LOG.warn("Cloudinary upload unconfirmed; verify avatar asset {} before cleanup", id);
            throw uploadFailed();
        }
    }

    public void destroy(String id) {
        if (id == null || !id.matches(PREFIX + "[0-9a-f-]{36}")) return;
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("public_id", id);
        parts.add("invalidate", "true");
        JsonNode response = post("destroy", parts);
        if (response == null || !java.util.Set.of("ok", "not found").contains(response.path("result").asText())) {
            throw new IllegalStateException("Cloudinary avatar deletion was not confirmed");
        }
    }

    private JsonNode post(String action, LinkedMultiValueMap<String, Object> parts) {
        return client.post().uri("/v1_1/{cloud}/image/{action}", cloud, action)
                .headers(headers -> headers.setBasicAuth(key, secret))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(parts).retrieve().body(JsonNode.class);
    }

    private static ApiException uploadFailed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "AVATAR_UPLOAD_FAILED", "Không tải được ảnh lên Cloudinary.");
    }

    public record Asset(String publicId, String url) {}
}
