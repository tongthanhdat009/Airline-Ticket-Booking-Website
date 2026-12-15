package com.example.j2ee.service;

import com.example.j2ee.model.OdooSyncLog;
import com.example.j2ee.repository.OdooSyncLogRepository;
import com.example.j2ee.dto.odoo.OdooSnapshot;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Trang thai + lich su dong bo Odoo cho trang admin /odoo.
 * Gửi lại theo trạng thái hiện tại để tránh tạo đơn đã hủy hoặc gửi dữ liệu cũ.
 */
@Service
@RequiredArgsConstructor
public class OdooSyncLogService {

    private final OdooSyncLogRepository repository;
    private final OdooChannelClient client;
    private final OdooExportService exports;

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

    public Map<String, Object> test() {
        return result(request(null, "test", "/catalog?channel_code=airline&limit=1", null, 0));
    }

    public void syncOrder(int id) {
        if (!hasChannelKey() && (secret == null || secret.isBlank())) {
            return;
        }
        OdooOrder order = exports.order(id);
        String status = order.snapshot().status();
        if (!"pending".equals(status) && (hasChannelKey() || "paid".equals(status))) {
            sync(order, hasChannelKey() ? "direct" : "connector", 0);
        }
    }

    public Map<String, Object> retry(String pnr) {
        if (pnr == null || pnr.isBlank()) {
            throw new IllegalArgumentException("PNR khong duoc de trong");
        }
        Pageable latest = PageRequest.of(0, 1, Sort.by("maLog").descending());
        String noFailure = "Khong co lan day that bai nao cua PNR " + pnr;
        OdooSyncLog last = repository.searchLogs(pnr, null, null, null, latest).stream()
                .filter(row -> row.getMaDonHang() != null).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(noFailure));
        OdooOrder order = exports.order(last.getMaDonHang());
        OdooSnapshot snapshot = order.snapshot();
        if (!snapshot.externalId().equals(last.getPnr()) || "pending".equals(snapshot.status())) {
            throw new IllegalArgumentException("Đơn hàng không đủ điều kiện đồng bộ");
        }
        // Phản hồi của thao tác trước có thể đến sau lỗi hủy, hoàn hoặc đối soát.
        if (!"paid".equals(snapshot.status())) {
            last = lastReversal(snapshot).orElse(last);
        } else if ("direct".equals(last.getTarget()) && last.isSuccess() && snapshot.paid() > 0) {
            last = repository.findFirstByMaDonHangAndTargetOrderByMaLogDesc(snapshot.id(), "reconcile")
                    .orElse(last);
        }
        if (last.isSuccess()) {
            throw new IllegalArgumentException(noFailure);
        }
        // Log cũ đánh dấu mọi lần thử lại là retry. Không dùng URL trong log để gửi khóa.
        String target = last.getTarget();
        if ("retry".equals(target)) {
            target = last.getEndpoint().endsWith("/ingest/airline") ? "connector" : "direct";
        }
        return result(sync(order, target, last.getRetryCount() + 1));
    }

    private boolean hasChannelKey() {
        return channelKey != null && !channelKey.isBlank();
    }

    private OdooSyncLog sync(OdooOrder order, String target, int retry) {
        OdooSnapshot snapshot = order.snapshot();
        if (!"paid".equals(snapshot.status())) {
            return cancelOrRefund(snapshot, retry);
        }
        // Chỉ cho phép tự lập hóa đơn khi tổng các dòng khớp số thực thu.
        if (snapshot.gross() + snapshot.services() - snapshot.discount() != snapshot.paid()
                || order.lines().isEmpty() || order.lines().stream().anyMatch(line -> line.price() < line.discount())) {
            return log(snapshot.externalId(), snapshot.id(), target, "connector".equals(target)
                            ? connectorUrl + "/ingest/airline" : directUrl + "/api/v1/channel/order_push",
                    snapshot.externalId(), null, false, "AMOUNT_MISMATCH",
                    "Cần đối soát số tiền đã thu và chi tiết đơn hàng", null, null, 0, retry);
        }
        if ("connector".equals(target)) {
            return request(snapshot, target, "/ingest/airline",
                    Map.of("event_id", snapshot.externalId(), "order", order.connectorPayload()), retry);
        }
        if (!"reconcile".equals(target)) {
            OdooSyncLog pushed = request(snapshot, "direct", "/order_push", order.directPayload(), retry);
            // Odoo có thể đã tạo đơn ngay cả khi phía gửi không nhận được phản hồi.
            OdooSnapshot current = exports.order(snapshot.id()).snapshot();
            if (!"paid".equals(current.status())) {
                return "pending".equals(current.status()) ? pushed : cancelOrRefund(current, retry);
            }
            if (!pushed.isSuccess() || snapshot.paid() == 0) {
                return pushed;
            }
        }
        OdooSyncLog reconciled = request(snapshot, "reconcile", "/reconcile", Map.of("channel_code", "airline",
                "transaction_ref", snapshot.transactionId(), "amount", snapshot.paid(),
                "note", "airline/" + snapshot.externalId()), retry);
        OdooSnapshot current = exports.order(snapshot.id()).snapshot();
        return "paid".equals(current.status()) || "pending".equals(current.status())
                ? reconciled : cancelOrRefund(current, retry);
    }

    private Optional<OdooSyncLog> lastReversal(OdooSnapshot snapshot) {
        String target = "cancelled".equals(snapshot.status()) ? "cancel" : "refund";
        return repository.findFirstByMaDonHangAndTargetOrderByMaLogDesc(snapshot.id(), target);
    }

    private OdooSyncLog cancelOrRefund(OdooSnapshot snapshot, int retry) {
        var completed = lastReversal(snapshot).filter(OdooSyncLog::isSuccess);
        if (completed.isPresent()) {
            return completed.get();
        }
        String path = "/order/" + snapshot.externalId();
        if ("cancelled".equals(snapshot.status())) {
            return request(snapshot, "cancel", path + "/cancel", Map.of("channel_code", "airline"), retry);
        }
        // API refund đảo toàn bộ hóa đơn nên khoản hoàn một phần cần đối soát riêng.
        if (snapshot.refunded() == 0 || snapshot.refunded() != snapshot.paid()) {
            return manualReview(snapshot, path, "PARTIAL_REFUND", retry);
        }
        String endpoint = directUrl + "/api/v1/channel" + path + "?channel_code=airline";
        long start = System.nanoTime();
        OdooChannelClient.Result read = client.send(endpoint, channelKey, false, null);
        if (!read.ok()) {
            return logResult(snapshot, "refund", endpoint, read, start, retry);
        }
        JsonNode data = read.data();
        String stage = data.path("stage").asText();
        if ("draft".equals(stage) || "cancel".equals(stage)) {
            return request(snapshot, "refund", path + "/cancel", Map.of("channel_code", "airline"), retry);
        }
        JsonNode invoices = data.path("invoices");
        JsonNode invoice = invoices.path(0);
        if (invoices.size() != 1 || !"posted".equals(invoice.path("state").asText())
                || invoice.path("name").asText().isBlank() || !"VND".equals(data.path("currency").asText())
                || invoice.path("amount_total").asDouble(-1) != snapshot.refunded()) {
            return manualReview(snapshot, path, "INVOICE_MISMATCH", retry);
        }
        return request(snapshot, "refund", path + "/refund", Map.of("channel_code", "airline",
                "invoice", invoice.path("name").asText(), "reason", "airline/" + snapshot.externalId(),
                "post", false), retry);
    }

    private OdooSyncLog manualReview(OdooSnapshot snapshot, String path, String error, int retry) {
        return log(snapshot.externalId(), snapshot.id(), "refund", directUrl + "/api/v1/channel" + path,
                snapshot.externalId(), null, false, error, "Cần đối soát khoản hoàn " + snapshot.refunded() + " VND",
                null, null, 0, retry);
    }

    private OdooSyncLog request(OdooSnapshot snapshot, String target, String path,
                                Map<String, Object> payload, int retry) {
        boolean connector = "connector".equals(target);
        String endpoint = (connector ? connectorUrl : directUrl + "/api/v1/channel") + path;
        long start = System.nanoTime();
        var response = client.send(endpoint, connector ? secret : channelKey, connector, payload);
        return logResult(snapshot, target, endpoint, response, start, retry);
    }

    private OdooSyncLog logResult(OdooSnapshot snapshot, String target, String endpoint,
                                  OdooChannelClient.Result response, long start, int retry) {
        String pnr = snapshot == null ? null : snapshot.externalId();
        String body = response.response();
        return log(pnr, snapshot == null ? null : snapshot.id(), target, endpoint, pnr, response.status(),
                response.ok(), response.error(), response.error(), response.request(),
                body == null ? null : body.substring(0, Math.min(body.length(), 2000)),
                (int) ((System.nanoTime() - start) / 1_000_000), retry);
    }

    private Map<String, Object> result(OdooSyncLog row) {
        Map<String, Object> result = new HashMap<>();
        result.put("ok", row.isSuccess());
        result.put("logId", row.getMaLog());
        result.put("httpStatus", row.getHttpStatus());
        result.put("durationMs", row.getDurationMs());
        if (!row.isSuccess()) {
            result.put("error", row.getMessage());
        }
        return result;
    }
}
