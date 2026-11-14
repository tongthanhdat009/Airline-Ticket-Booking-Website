-- V28: Bang log dong bo Odoo + quyen ODOO_SYNC cho admin
-- 1. odoo_sync_log: append-only (khong soft-delete, theo AuditLog), FK logic (khong FK cung)
-- 2. chuc_nang ODOO_SYNC (ma 23) + phan_quyen cho SUPER_ADMIN/QUAN_LY/KE_TOAN

CREATE TABLE IF NOT EXISTS `odoo_sync_log` (
  `ma_log` BIGINT PRIMARY KEY NOT NULL AUTO_INCREMENT,
  `pnr` VARCHAR(6) NULL COMMENT 'PNR DonHang, NULL khi test ket noi',
  `ma_don_hang` INT NULL COMMENT 'FK logic donhang.madonhang (khong FK cung de log song khi don bi xoa cung)',
  `channel_code` VARCHAR(20) NOT NULL DEFAULT 'airline',
  `target` VARCHAR(20) NOT NULL COMMENT 'connector (legacy :8090 HMAC) | direct (:8069 X-Channel-Key)',
  `endpoint` VARCHAR(255) NOT NULL COMMENT 'URL day du da goi',
  `external_id` VARCHAR(64) NULL COMMENT 'Idempotency key gui di (=pnr)',
  `http_status` INT NULL COMMENT 'HTTP status nhan ve, NULL khi loi mang/timeout',
  `success` TINYINT(1) NOT NULL DEFAULT 0,
  `error_code` VARCHAR(50) NULL COMMENT 'TIMEOUT | HTTP_4xx/5xx | SKIPPED_NO_SECRET | EXCEPTION ...',
  `message` VARCHAR(500) NULL COMMENT 'Thong diep loi / ly do skip',
  `request_payload` TEXT NULL COMMENT 'JSON da gui (SYNC_CONTRACT shape)',
  `response_body` VARCHAR(2000) NULL COMMENT 'Body tra ve (cat ngan)',
  `duration_ms` INT NULL,
  `retry_count` INT NOT NULL DEFAULT 0,
  `ngay_tao` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX `idx_odoo_log_pnr` (`pnr`),
  INDEX `idx_odoo_log_external` (`external_id`),
  INDEX `idx_odoo_log_status` (`success`, `ngay_tao`),
  INDEX `idx_odoo_log_target` (`target`, `ngay_tao`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO `chuc_nang` (`ma_chuc_nang`, `ma_code`, `ten_chuc_nang`, `nhom`)
SELECT 23, 'ODOO_SYNC', 'Đồng bộ Odoo', 'Hệ thống'
WHERE NOT EXISTS (SELECT 1 FROM `chuc_nang` WHERE `ma_chuc_nang` = 23);

INSERT INTO `phan_quyen` (`ma_vai_tro`, `ma_chuc_nang`, `ma_hanh_dong`)
SELECT 1, 23, 'MANAGE'
WHERE NOT EXISTS (SELECT 1 FROM `phan_quyen` WHERE `ma_vai_tro` = 1 AND `ma_chuc_nang` = 23 AND `ma_hanh_dong` = 'MANAGE');

INSERT INTO `phan_quyen` (`ma_vai_tro`, `ma_chuc_nang`, `ma_hanh_dong`)
SELECT 2, 23, 'VIEW'
WHERE NOT EXISTS (SELECT 1 FROM `phan_quyen` WHERE `ma_vai_tro` = 2 AND `ma_chuc_nang` = 23 AND `ma_hanh_dong` = 'VIEW');

INSERT INTO `phan_quyen` (`ma_vai_tro`, `ma_chuc_nang`, `ma_hanh_dong`)
SELECT 2, 23, 'UPDATE'
WHERE NOT EXISTS (SELECT 1 FROM `phan_quyen` WHERE `ma_vai_tro` = 2 AND `ma_chuc_nang` = 23 AND `ma_hanh_dong` = 'UPDATE');

INSERT INTO `phan_quyen` (`ma_vai_tro`, `ma_chuc_nang`, `ma_hanh_dong`)
SELECT 4, 23, 'VIEW'
WHERE NOT EXISTS (SELECT 1 FROM `phan_quyen` WHERE `ma_vai_tro` = 4 AND `ma_chuc_nang` = 23 AND `ma_hanh_dong` = 'VIEW');
