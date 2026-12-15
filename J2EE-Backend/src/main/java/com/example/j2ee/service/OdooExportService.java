package com.example.j2ee.service;

import com.example.j2ee.model.DatCho;
import com.example.j2ee.dto.odoo.OdooSnapshot;
import com.example.j2ee.model.HoanTien;
import com.example.j2ee.model.DonHang;
import org.springframework.data.domain.Pageable;
import com.example.j2ee.repository.DonHangRepository;
import com.example.j2ee.repository.HoanTienRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.stream.Collectors;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Export đơn đã thanh toán cho odoo-connector-service (batch reconcile).
 *
 * Payload dùng chung shape UnifiedOrder với webhook realtime (OdooHookService)
 * để connector ingest cả hai đường bằng một model.
 */
@Service
public class OdooExportService {

    public static final String PAID_STATUS = "ĐÃ THANH TOÁN";
    public static final String REFUNDED_STATUS = "DA_HOAN_TIEN";
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final DonHangRepository donHangRepository;
    private final HoanTienRepository hoanTienRepository;

    public OdooExportService(DonHangRepository donHangRepository, HoanTienRepository hoanTienRepository) {
        this.donHangRepository = donHangRepository;
        this.hoanTienRepository = hoanTienRepository;
    }

    @Transactional(readOnly = true)
    public ExportResult paidOrders(String since) {
        LocalDateTime sinceAt = parseSince(since);
        List<DonHang> orders = donHangRepository.findPaidForExport(PAID_STATUS, sinceAt);

        List<Map<String, Object>> data = new ArrayList<>();
        LocalDateTime cursor = sinceAt;
        for (DonHang donHang : orders) {
            data.add(OdooOrder.from(donHang, 0).connectorPayload());
            if (donHang.getUpdatedAt() != null && donHang.getUpdatedAt().isAfter(cursor)) {
                cursor = donHang.getUpdatedAt();
            }
        }
        return new ExportResult(data, cursor.format(ISO));
    }

    /**
     * Hoàn tiền đã xử lý, gom theo đơn (PNR) để connector tạo credit note.
     * Mỗi lần hoàn = 1 ghế, nên payload mang kèm dòng hàng tương ứng.
     */
    @Transactional(readOnly = true)
    public ExportResult refundedOrders(String since) {
        LocalDateTime sinceAt = parseSince(since);
        List<HoanTien> refunds = hoanTienRepository.findRefundedForExport(REFUNDED_STATUS, sinceAt);

        List<Map<String, Object>> data = new ArrayList<>();
        LocalDateTime cursor = sinceAt;
        for (HoanTien h : refunds) {
            DatCho datCho = h.getDatCho();
            DonHang donHang = datCho != null ? datCho.getDonHang() : null;
            if (donHang == null || donHang.getPnr() == null) {
                continue;
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("source", "airline");
            item.put("source_order_id", donHang.getPnr());
            item.put("refund_id", "HP-" + h.getMaHP());
            item.put("amount_vnd", OdooOrder.vnd(h.getSoTienHoan()));
            item.put("reason", h.getLyDoHoanTien() != null ? h.getLyDoHoanTien() : "");
            item.put("refunded_at", h.getNgayHoan() != null ? h.getNgayHoan().format(ISO) : "");
            item.put("lines", List.of(OdooOrder.ticket(datCho, 0).connectorLine()));
            data.add(item);
            if (h.getNgayHoan() != null && h.getNgayHoan().isAfter(cursor)) {
                cursor = h.getNgayHoan();
            }
        }
        return new ExportResult(data, cursor.format(ISO));
    }

    @Transactional(readOnly = true)
    public OdooSnapshot.Page snapshots(int after, int limit) {
        List<Integer> ids = donHangRepository.findIdsAfter(after, Pageable.ofSize(limit + 1));
        boolean more = ids.size() > limit;
        List<OdooSnapshot> items = orders(more ? ids.subList(0, limit) : ids)
                .stream().map(OdooOrder::snapshot).toList();
        return new OdooSnapshot.Page(items, more);
    }

    @Transactional(readOnly = true)
    public OdooOrder order(int id) {
        return orders(List.of(id)).stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng " + id));
    }

    private List<OdooOrder> orders(List<Integer> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Integer, Long> refunds = hoanTienRepository.completedByOrder(ids).stream()
                .collect(Collectors.toMap(HoanTienRepository.OrderRefund::getOrderId,
                        row -> OdooOrder.vnd(row.getAmount())));
        return donHangRepository.findByMaDonHangInOrderByMaDonHangAsc(ids).stream()
                .map(order -> OdooOrder.from(order, refunds.getOrDefault(order.getMaDonHang(), 0L)))
                .toList();
    }

    private LocalDateTime parseSince(String since) {
        if (since == null || since.isBlank()) {
            return LocalDateTime.of(1970, 1, 1, 0, 0);
        }
        try {
            return LocalDateTime.parse(since.trim());
        } catch (Exception e) {
            return LocalDateTime.of(1970, 1, 1, 0, 0);
        }
    }

    /** Kết quả export: danh sách payload + cursor cho lần pull sau. */
    public record ExportResult(List<Map<String, Object>> data, String cursor) {
    }
}
