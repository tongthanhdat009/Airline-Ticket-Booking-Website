package com.example.j2ee.service;

import com.example.j2ee.model.OdooSyncLog;
import com.example.j2ee.repository.OdooSyncLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Trang thai + lich su dong bo Odoo cho trang admin /odoo.
 * Retry phat lai payload da luu (khong can entity DonHang detached).
 */
@Service
@RequiredArgsConstructor
public class OdooSyncLogService {

    private final OdooSyncLogRepository repository;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    @Value("${odoo.connector.url:http://localhost:8090}")
    private String connectorUrl;

    @Value("${odoo.webhook.secret:}")
    private String secret;

    @Value("${odoo.direct.url:http://localhost:8069}")
    private String directUrl;

    @Value("${odoo.direct.channel-key:}")
    private String channelKey;

    @Transactional
    public OdooSyncLog log(String pnr, Integer maDonHang, String target, String endpoint,
                           String externalId, Integer httpStatus, boolean success,
                           String errorCode, String message, String requestPayload,
                           String responseBody, Integer durationMs, int retryCount) {
        OdooSyncLog l = new OdooSyncLog();
        l.setPnr(pnr);
        l.setMaDonHang(maDonHang);
        l.setChannelCode("airline");
        l.setTarget(target);
        l.setEndpoint(endpoint);
        l.setExternalId(externalId);
        l.setHttpStatus(httpStatus);
        l.setSuccess(success);
        l.setErrorCode(errorCode);
        l.setMessage(message);
        l.setRequestPayload(requestPayload);
        l.setResponseBody(responseBody);
        l.setDurationMs(durationMs);
        l.setRetryCount(retryCount);
        return repository.save(l);
    }

    public Map<String, Object> status() {
        LocalDateTime week = LocalDateTime.now().minusDays(7);
        Map<String, Object> configured = new HashMap<>();
        configured.put("connectorUrl", connectorUrl);
        configured.put("webhookSecretSet", secret != null && !secret.isBlank());
        configured.put("directUrl", directUrl);
        configured.put("channelCode", "airline");
        configured.put("channelKeySet", channelKey != null && !channelKey.isBlank());
        Map<String, Object> out = new HashMap<>();
        out.put("configured", configured);
        out.put("success7d", repository.countBySuccessAndNgayTaoAfter(true, week));
        out.put("failed7d", repository.countBySuccessAndNgayTaoAfter(false, week));
        out.put("lastPush", repository.findTopByOrderByNgayTaoDesc().orElse(null));
        out.put("lastError", repository.findTopBySuccessFalseOrderByNgayTaoDesc().orElse(null));
        return out;
    }

    public Page<OdooSyncLog> logs(String pnr, String target, Boolean success, String search, Pageable pageable) {
        return repository.searchLogs(emptyToNull(pnr), emptyToNull(target), success, emptyToNull(search), pageable);
    }

    private String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    /**
     * Ping Odoo master: GET /api/v1/channel/catalog?limit=1 (read-only, re, universal).
     */
    public Map<String, Object> test() {
        String endpoint = directUrl + "/api/v1/channel/catalog?channel_code=airline&limit=1";
        long start = System.currentTimeMillis();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("X-Channel-Key", channelKey == null ? "" : channelKey)
                    .timeout(java.time.Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            boolean ok = res.statusCode() >= 200 && res.statusCode() < 300;
            int duration = (int) (System.currentTimeMillis() - start);
            log(null, null, "test", endpoint, null, res.statusCode(), ok, ok ? null : "HTTP_" + res.statusCode(),
                    ok ? null : "Odoo test rejected: HTTP " + res.statusCode(), null,
                    res.body() == null ? null : res.body().substring(0, Math.min(res.body().length(), 2000)),
                    duration, 0);
            Map<String, Object> out = new HashMap<>();
            out.put("ok", ok);
            out.put("httpStatus", res.statusCode());
            out.put("durationMs", duration);
            return out;
        } catch (Exception e) {
            int duration = (int) (System.currentTimeMillis() - start);
            log(null, null, "test", endpoint, null, null, false, "TIMEOUT",
                    "Khong ket noi duoc Odoo master", null, null, duration, 0);
            Map<String, Object> out = new HashMap<>();
            out.put("ok", false);
            out.put("error", "Khong ket noi duoc Odoo master");
            return out;
        }
    }

    /**
     * Phat lai lan day that bai gan nhat cua PNR (dung payload da luu).
     */
    public Map<String, Object> retry(String pnr) {
        if (pnr == null || pnr.isBlank()) {
            throw new IllegalArgumentException("PNR khong duoc de trong");
        }
        OdooSyncLog last = repository.searchLogs(pnr, null, false, null,
                Pageable.ofSize(1)).stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Khong co lan day that bai nao cua PNR " + pnr));
        long start = System.currentTimeMillis();
        try {
            boolean ok;
            Integer httpStatus;
            String errorCode = null;
            String message = null;
            String responseBody = null;
            if ("direct".equals(last.getTarget())) {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(last.getEndpoint()))
                        .header("Content-Type", "application/json")
                        .header("X-Channel-Key", channelKey == null ? "" : channelKey)
                        .timeout(java.time.Duration.ofSeconds(10))
                        .POST(HttpRequest.BodyPublishers.ofString(
                                last.getRequestPayload() == null ? "{}" : last.getRequestPayload()))
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                httpStatus = res.statusCode();
                ok = httpStatus >= 200 && httpStatus < 300;
                responseBody = res.body() == null ? null : res.body().substring(0, Math.min(res.body().length(), 2000));
                if (!ok) {
                    errorCode = "HTTP_" + httpStatus;
                    message = "Odoo retry rejected: HTTP " + httpStatus;
                }
            } else {
                String json = last.getRequestPayload() == null ? "{}" : last.getRequestPayload();
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(last.getEndpoint()))
                        .header("Content-Type", "application/json")
                        .header("X-Signature", hmac(json))
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                http.send(req, HttpResponse.BodyHandlers.discarding());
                ok = true;
                httpStatus = null;
                errorCode = null;
            }
            int duration = (int) (System.currentTimeMillis() - start);
            OdooSyncLog row = log(last.getPnr(), last.getMaDonHang(), "retry", last.getEndpoint(),
                    last.getExternalId(), httpStatus, ok, errorCode, message,
                    last.getRequestPayload(), responseBody, duration, last.getRetryCount() + 1);
            Map<String, Object> out = new HashMap<>();
            out.put("ok", ok);
            out.put("logId", row.getMaLog());
            out.put("httpStatus", httpStatus);
            return out;
        } catch (Exception e) {
            int duration = (int) (System.currentTimeMillis() - start);
            OdooSyncLog row = log(last.getPnr(), last.getMaDonHang(), "retry", last.getEndpoint(),
                    last.getExternalId(), null, false, "EXCEPTION", e.getMessage(),
                    last.getRequestPayload(), null, duration, last.getRetryCount() + 1);
            Map<String, Object> out = new HashMap<>();
            out.put("ok", false);
            out.put("logId", row.getMaLog());
            out.put("error", "Khong ket noi duoc Odoo master");
            return out;
        }
    }

    private String hmac(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] h = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : h) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
