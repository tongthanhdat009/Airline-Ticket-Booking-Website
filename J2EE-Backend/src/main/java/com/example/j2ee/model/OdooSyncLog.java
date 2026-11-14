package com.example.j2ee.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Log dong bo Odoo: append-only (khong soft-delete, giong AuditLog).
 * FK logic (pnr/maDonHang), khong FK cung de log song khi don bi xoa cung.
 */
@Entity
@Table(name = "odoo_sync_log")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OdooSyncLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ma_log")
    private Long maLog;

    @Column(name = "pnr", length = 6)
    private String pnr;

    @Column(name = "ma_don_hang")
    private Integer maDonHang;

    @Column(name = "channel_code", nullable = false, length = 20)
    private String channelCode = "airline";

    /** connector (legacy :8090 HMAC) | direct (:8069 X-Channel-Key) | test */
    @Column(name = "target", nullable = false, length = 20)
    private String target;

    @Column(name = "endpoint", nullable = false, length = 255)
    private String endpoint;

    @Column(name = "external_id", length = 64)
    private String externalId;

    @Column(name = "http_status")
    private Integer httpStatus;

    @Column(name = "success", nullable = false)
    private boolean success;

    @Column(name = "error_code", length = 50)
    private String errorCode;

    @Column(name = "message", length = 500)
    private String message;

    @Column(name = "request_payload", columnDefinition = "TEXT")
    private String requestPayload;

    @Column(name = "response_body", length = 2000)
    private String responseBody;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "ngay_tao", nullable = false)
    private LocalDateTime ngayTao;

    @PrePersist
    void onCreate() {
        if (ngayTao == null) {
            ngayTao = LocalDateTime.now();
        }
    }
}
