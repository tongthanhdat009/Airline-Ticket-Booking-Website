package com.example.j2ee.service;

import com.example.j2ee.dto.odoo.OdooSnapshot;
import com.example.j2ee.model.DatCho;
import com.example.j2ee.model.DatChoDichVu;
import com.example.j2ee.model.DonHang;
import com.example.j2ee.model.KhuyenMaiDatCho;
import com.example.j2ee.model.TrangThaiThanhToan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Đọc dữ liệu khi còn giao dịch JPA. Chỉ snapshot được trả về qua API báo cáo. */
record OdooOrder(OdooSnapshot snapshot, List<Line> lines, Map<String, String> customer) {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

    record Line(String sku, String name, int qty, long price, long discount) {
        Map<String, Object> connectorLine() {
            return Map.of("sku", sku, "name", name, "qty", qty, "unit_price_vnd", price, "is_service", true);
        }

        Map<String, Object> directLine() {
            return Map.of("sku", sku, "qty", qty, "price_vnd", price - discount);
        }
    }

    static OdooOrder from(DonHang order, long refunded) {
        List<Line> lines = new ArrayList<>();
        long fares = 0;
        long services = 0;
        BigDecimal coupons = BigDecimal.ZERO;
        // Odoo so sánh cả thứ tự dòng khi kiểm tra trùng PNR.
        for (DatCho seat : sorted(order.getDanhSachDatCho(), Comparator.comparingInt(DatCho::getMaDatCho))) {
            long previousDiscount = vnd(coupons);
            if (seat.getDanhSachKhuyenMai() != null) {
                for (KhuyenMaiDatCho coupon : seat.getDanhSachKhuyenMai()) {
                    coupons = coupons.add(coupon.getSoTienGiam());
                }
            }
            Line ticket = ticket(seat, vnd(coupons) - previousDiscount);
            lines.add(ticket);
            fares += ticket.price();
            for (DatChoDichVu service : sorted(seat.getDanhSachDichVu(),
                    Comparator.comparingInt(OdooOrder::serviceId))) {
                String name = service.getLuaChonDichVu() == null ? null : service.getLuaChonDichVu().getTenLuaChon();
                long price = vnd(service.getDonGia());
                lines.add(new Line("SVC-" + serviceId(service), Objects.toString(name, "Dich vu"),
                        service.getSoLuong(), price, 0));
                services += price * service.getSoLuong();
            }
        }

        TrangThaiThanhToan payment = order.getTrangThaiThanhToan();
        char flag = payment == null ? 'N' : payment.getDaThanhToan();
        boolean cancelled = flag == 'H' || "ĐÃ HỦY".equals(order.getTrangThai()) || "DA HUY".equals(order.getTrangThai());
        boolean captured = flag == 'Y' || flag == 'R' || OdooExportService.PAID_STATUS.equals(order.getTrangThai());
        long discount = vnd(coupons);
        long total = vnd(order.getTongGia());
        long paid = 0;
        if (captured) {
            paid = payment != null && payment.getSoTien() != null ? vnd(payment.getSoTien()) : total;
        }

        // Tổng thanh toán có cả thuế/phí chung, trong khi giave chỉ lưu giá cơ bản.
        // Gộp phần chênh vào dòng vé đầu tiên để tổng dòng bằng đúng số tiền của đơn.
        long gross = Math.max(fares, total + discount - services);
        if (!lines.isEmpty() && gross != fares) {
            Line first = lines.getFirst();
            lines.set(0, new Line(first.sku(), first.name(), 1, first.price() + gross - fares, first.discount()));
        }
        String method = payment == null ? "" : Objects.toString(payment.getPhuongThucThanhToan(), "");
        String ref = payment == null ? "" : Objects.toString(payment.getTransactionCode(), "");
        boolean isConfirmationCode = ref.startsWith("CF-");
        if (!captured || isConfirmationCode) {
            ref = "";
        }
        if (captured && (ref.isBlank() || ref.length() > 64)) {
            ref = "AIRLINE-" + order.getPnr();
        }
        String orderedAt = order.getNgayDat() == null ? "" :
                order.getNgayDat().atZone(VIETNAM).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        OdooSnapshot snapshot = new OdooSnapshot(order.getMaDonHang(), order.getPnr(), orderedAt,
                status(captured, cancelled, paid, refunded), gross, discount, services, paid, refunded, method, ref);
        String name = order.getHanhKhachNguoiDat() == null ? "" : order.getHanhKhachNguoiDat().getHoVaTen();
        return new OdooOrder(snapshot, List.copyOf(lines), Map.of(
                "name", Objects.toString(name, ""),
                "phone", Objects.toString(order.getSoDienThoaiNguoiDat(), ""),
                "email", Objects.toString(order.getEmailNguoiDat(), "")));
    }

    private static String status(boolean captured, boolean cancelled, long paid, long refunded) {
        if (refunded > 0) {
            return refunded < paid ? "partial_refund" : "refunded";
        }
        if (cancelled) {
            return "cancelled";
        }
        return captured ? "paid" : "pending";
    }

    private static int serviceId(DatChoDichVu service) {
        return service.getId() != null ? service.getId().getMaLuaChon() : service.getLuaChonDichVu().getMaLuaChon();
    }

    private static <T> List<T> sorted(Set<T> rows, Comparator<T> order) {
        return rows == null ? List.of() : rows.stream().sorted(order).toList();
    }

    static long vnd(BigDecimal value) {
        return value == null ? 0 : value.max(BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    static Line ticket(DatCho seat, long discount) {
        String flight = seat.getChuyenBay() == null ? "?" : String.valueOf(seat.getChuyenBay().getMaChuyenBay());
        String fare = seat.getHangVe() == null ? "?" : String.valueOf(seat.getHangVe().getMaHangVe());
        return new Line("FLIGHT-" + flight + "-" + fare, "Ve " + fare + " chuyen " + flight,
                1, vnd(seat.getGiaVe()), discount);
    }

    Map<String, Object> directPayload() {
        return Map.of("channel_code", "airline", "external_id", snapshot.externalId(),
                "items", lines.stream().map(Line::directLine).toList(),
                "customer", customer, "payment_method", "internal");
    }

    Map<String, Object> connectorPayload() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "airline");
        body.put("source_order_id", snapshot.externalId());
        body.put("customer_name", customer.get("name"));
        body.put("customer_email", customer.get("email"));
        body.put("customer_phone", customer.get("phone"));
        body.put("address", "");
        body.put("lines", lines.stream().map(Line::connectorLine).toList());
        body.put("discount_vnd", snapshot.discount());
        body.put("shipping_vnd", 0);
        body.put("paid_vnd", snapshot.paid());
        body.put("payment_method", snapshot.paymentMethod());
        body.put("provider_ref", snapshot.transactionId());
        body.put("origin_note", "airline:donhang:" + snapshot.id());
        return body;
    }
}
