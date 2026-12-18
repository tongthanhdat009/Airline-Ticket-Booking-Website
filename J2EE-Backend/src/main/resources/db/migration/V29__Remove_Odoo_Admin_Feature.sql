-- Gỡ chức năng đồng bộ và các quyền tương ứng. Giữ lịch sử đồng bộ để tra cứu.
DELETE FROM `phan_quyen`
WHERE `ma_chuc_nang` IN (SELECT `ma_chuc_nang` FROM `chuc_nang` WHERE `ma_code` = 'ODOO_SYNC');

DELETE FROM `chuc_nang` WHERE `ma_code` = 'ODOO_SYNC';
