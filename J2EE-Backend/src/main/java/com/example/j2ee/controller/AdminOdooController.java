package com.example.j2ee.controller;

import com.example.j2ee.annotation.RequirePermission;
import com.example.j2ee.dto.ApiResponse;
import com.example.j2ee.model.OdooSyncLog;
import com.example.j2ee.service.OdooSyncLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Admin Odoo: trang thai ket noi, lich su day don, kiem tra, retry.
 * Log chi append (khong xoa/sua), response dung ApiResponse nhu moi endpoint admin.
 */
@RestController
@RequestMapping("/admin/odoo")
@RequiredArgsConstructor
@Tag(name = "Admin Odoo", description = "API trang thai + lich su dong bo Odoo")
public class AdminOdooController {

    private final OdooSyncLogService odooSyncLogService;

    @GetMapping("/status")
    @RequirePermission(feature = "ODOO_SYNC", action = "VIEW")
    @Operation(summary = "Trang thai ket noi Odoo", description = "Yeu cau quyen ODOO_SYNC_VIEW")
    public ResponseEntity<ApiResponse<Map<String, Object>>> status() {
        return ResponseEntity.ok(ApiResponse.success("Lay trang thai Odoo thanh cong", odooSyncLogService.status()));
    }

    @GetMapping("/logs")
    @RequirePermission(feature = "ODOO_SYNC", action = "VIEW")
    @Operation(summary = "Lich su day don Odoo", description = "Yeu cau quyen ODOO_SYNC_VIEW")
    public ResponseEntity<ApiResponse<Page<OdooSyncLog>>> logs(
            @RequestParam(required = false) String pnr,
            @RequestParam(required = false) String target,
            @RequestParam(required = false) Boolean success,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("ngayTao").descending());
        Page<OdooSyncLog> logs = odooSyncLogService.logs(pnr, target, success, search, pageable);
        return ResponseEntity.ok(ApiResponse.success("Lay lich su Odoo thanh cong", logs));
    }

    @PostMapping("/test")
    @RequirePermission(feature = "ODOO_SYNC", action = "UPDATE")
    @Operation(summary = "Kiem tra ket noi Odoo", description = "Yeu cau quyen ODOO_SYNC_UPDATE")
    public ResponseEntity<ApiResponse<Map<String, Object>>> test() {
        return ResponseEntity.ok(ApiResponse.success("Kiem tra ket noi Odoo xong", odooSyncLogService.test()));
    }

    @PostMapping("/retry")
    @RequirePermission(feature = "ODOO_SYNC", action = "UPDATE")
    @Operation(summary = "Phat lai don that bai", description = "Yeu cau quyen ODOO_SYNC_UPDATE")
    public ResponseEntity<ApiResponse<Map<String, Object>>> retry(@RequestParam String pnr) {
        try {
            Map<String, Object> out = odooSyncLogService.retry(pnr);
            return ResponseEntity.ok(ApiResponse.success("Phat lai don xong", out));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }
}
