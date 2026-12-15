package com.example.j2ee.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

/** Cùng một giao thức cho lần gửi đầu, kiểm tra kết nối và gửi lại. */
@Component
class OdooChannelClient {
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    OdooChannelClient() {
        this(HttpClient.newHttpClient());
    }

    OdooChannelClient(HttpClient http) {
        this.http = http;
    }

    record Result(Integer status, String error, String request, String response, JsonNode data) {
        boolean ok() {
            return error == null;
        }
    }

    Result send(String endpoint, String key, boolean connector, Map<String, Object> payload) {
        String json = null;
        Integer status = null;
        String body = null;
        try {
            if (payload != null) {
                json = mapper.writeValueAsString(payload);
            }
            if (key == null || key.isBlank()) {
                return new Result(null, "MISSING_KEY", json, null, MissingNode.getInstance());
            }
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10));
            if (connector) {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                request.header("X-Signature", HexFormat.of().formatHex(mac.doFinal(json.getBytes(StandardCharsets.UTF_8))));
            } else {
                request.header("X-Channel-Key", key);
            }
            if (json != null) {
                request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
            }
            HttpResponse<String> res = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            status = res.statusCode();
            body = res.body();
            if (status < 200 || status >= 300) {
                return new Result(status, "HTTP_" + status, json, body, MissingNode.getInstance());
            }
            JsonNode reply = body == null || body.isBlank() ? MissingNode.getInstance() : mapper.readTree(body);
            if (!reply.path("success").asBoolean(connector) || !reply.path("ok").asBoolean(true)) {
                return new Result(status, "REJECTED", json, body, MissingNode.getInstance());
            }
            return new Result(status, null, json, body, reply.path("data"));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new Result(status, "INTERRUPTED", json, body, MissingNode.getInstance());
        } catch (Exception ex) {
            return new Result(status, status == null ? "CONNECTION_ERROR" : "INVALID_RESPONSE",
                    json, body, MissingNode.getInstance());
        }
    }
}
