package com.example.j2ee.service;

import com.example.j2ee.annotation.Auditable;
import com.example.j2ee.dto.donhang.DonHangDetailResponse;
import com.example.j2ee.dto.donhang.DonHangResponse;
import com.example.j2ee.dto.donhang.HuyDonHangRequest;
import com.example.j2ee.dto.donhang.UpdateTrangThaiDonHangRequest;
import com.example.j2ee.model.ChiTietChuyenBay;
import com.example.j2ee.model.DatCho;
import com.example.j2ee.model.DonHang;
import com.example.j2ee.model.HoaDon;
import com.example.j2ee.model.HoanTien;
import com.example.j2ee.model.TrangThaiThanhToan;
import com.example.j2ee.repository.DatChoRepository;
import com.example.j2ee.repository.DonHangRepository;
import com.example.j2ee.repository.HoaDonRepository;
import com.example.j2ee.repository.HoanTienRepository;
import com.example.j2ee.repository.TrangThaiThanhToanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DonHangService {

    private final DonHangRepository donHangRepository;
    private final DatChoRepository datChoRepository;
    private final HoanTienRepository hoanTienRepository;
    private final TrangThaiThanhToanRepository trangThaiThanhToanRepository;
    private final HoaDonRepository hoaDonRepository;
    private final OdooHookService odooHookService;

    /**
     * Lấy danh sách đơn hàng với bộ lọc và sắp xếp
     */
    public List<DonHangResponse> getAllDonHang(
            String trangThai,
            String email,
            String soDienThoai,
            String pnr,
            LocalDateTime tuNgay,
            LocalDateTime denNgay,
            BigDecimal tuGia,
            BigDecimal denGia,
            String sort) {
        Specification<DonHang> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Filter by status (trạng thái)
            if (trangThai != null && !trangThai.isEmpty()) {
                predicates.add(cb.equal(root.get("trangThai"), trangThai));
            }

            // Filter by email
            if (email != null && !email.isEmpty()) {
                predicates.add(cb.like(
                        cb.lower(root.get("emailNguoiDat")),
                        "%" + email.toLowerCase() + "%"));
            }

            // Filter by phone number
            if (soDienThoai != null && !soDienThoai.isEmpty()) {
                predicates.add(cb.like(
                        root.get("soDienThoaiNguoiDat"),
                        "%" + soDienThoai + "%"));
            }

            // Filter by PNR
            if (pnr != null && !pnr.isEmpty()) {
                predicates.add(cb.like(
                        cb.upper(root.get("pnr")),
                        "%" + pnr.toUpperCase() + "%"));
            }

            // Filter by date range (ngày đặt)
            if (tuNgay != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("ngayDat"), tuNgay));
            }
            if (denNgay != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("ngayDat"), denNgay));
            }

            // Filter by price range (tổng giá)
            if (tuGia != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("tongGia"), tuGia));
            }
            if (denGia != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("tongGia"), denGia));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        // Apply sorting
        List<DonHang> donHangList;
        if (sort != null && !sort.isEmpty()) {
            org.springframework.data.domain.Sort sortOption = createSortOption(sort);
            donHangList = donHangRepository.findAll(spec, sortOption);
        } else {
            // Default sort by order date descending
            donHangList = donHangRepository.findAll(
                    spec,
                    org.springframework.data.domain.Sort.by(
                            org.springframework.data.domain.Sort.Direction.DESC,
                            "ngayDat"));
        }

        return donHangList.stream()
                .map(this::mapToResponse)
                .toList();
    }

    /**
     * Tạo tùy chọn sắp xếp dựa trên tham số sort
     * Format: "field" hoặc "field:asc" hoặc "field:desc"
     */
    private org.springframework.data.domain.Sort createSortOption(String sort) {
        String[] parts = sort.split(":");
        String field = parts[0];
        org.springframework.data.domain.Sort.Direction direction = org.springframework.data.domain.Sort.Direction.DESC;

        if (parts.length > 1) {
            String dir = parts[1].toLowerCase();
            if ("asc".equals(dir)) {
                direction = org.springframework.data.domain.Sort.Direction.ASC;
            }
        }

        // Map field names to entity fields
        String entityField = mapSortField(field);
        return org.springframework.data.domain.Sort.by(direction, entityField);
    }

    /**
     * Mapping tham số sort sang field thực tế trong entity
     */
    private String mapSortField(String field) {
        return switch (field.toLowerCase()) {
            case "ngaydat" -> "ngayDat";
            case "tonggia" -> "tongGia";
            case "trangthai" -> "trangThai";
            case "pnr" -> "pnr";
            default -> "ngayDat"; // Default sort field
        };
    }

    /**
     * Lấy chi tiết đơn hàng theo ID
     */
    public DonHangDetailResponse getDonHangById(int id) {
        DonHang donHang = donHangRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng với ID: " + id));

        return mapToDetailResponse(donHang);
    }

    /**
     * Tìm đơn hàng theo mã PNR
     */
    public DonHangDetailResponse getDonHangByPnr(String pnr) {
        DonHang donHang = donHangRepository.findByPnr(pnr)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng với PNR: " + pnr));

        return mapToDetailResponse(donHang);
    }

    /**
     * Cập nhật trạng thái đơn hàng
     */
    @Auditable(action = "CẬP_NHẬT_TRẠNG_THÁI", table = "donhang", paramName = "id",
               description = "Cập nhật trạng thái đơn hàng")
    @CacheEvict(value = { "thongKeTongQuan", "doanhThuTheoNgay", "thongKeNgay" }, allEntries = true)
    @Transactional
    public DonHangResponse updateTrangThai(int id, UpdateTrangThaiDonHangRequest request) {
        // Tìm đơn hàng theo ID
        DonHang donHang = findForStatusChange(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng với ID: " + id));

        String currentStatus = donHang.getTrangThai();
        String newStatus = request.getTrangThai();

        // Validate trạng thái mới
        if (!isValidStatus(newStatus)) {
            throw new IllegalArgumentException(
                    "Trạng thái không hợp lệ. Giá trị hợp lệ: CHỜ THANH TOÁN, ĐÃ THANH TOÁN, ĐÃ HỦY");
        }

        // Validate chuyển đổi trạng thái
        if (!isValidStateTransition(currentStatus, newStatus)) {
            throw new IllegalArgumentException(
                    "Không thể chuyển từ trạng thái '" + currentStatus + "' sang '" + newStatus + "'");
        }

        if ("ĐÃ THANH TOÁN".equals(newStatus)) {
            approvePayment(donHang);
        } else {
            donHang.setTrangThai(newStatus);
            donHangRepository.save(donHang);
            if ("ĐÃ THANH TOÁN".equals(currentStatus)) {
                odooHookService.fireChangedAsync(id);
            }
        }

        // Map và trả về response
        return mapToResponse(donHang);
    }

    private Optional<DonHang> findForStatusChange(int id) {
        // Đơn cũ có thể chưa có bản ghi thanh toán để khóa cùng đơn.
        return donHangRepository.findByIdForPaymentUpdate(id).or(() -> donHangRepository.findById(id));
    }

    private void approvePayment(DonHang donHang) {
        TrangThaiThanhToan payment = donHang.getTrangThaiThanhToan();
        if (payment != null) {
            if (payment.getDaThanhToan() == 'H' || payment.getDaThanhToan() == 'R') {
                throw new IllegalArgumentException("Giao dịch đã bị hủy hoặc hoàn tiền");
            }
            payment.setDaThanhToan('Y');
            payment.setTrangThai("COMPLETED");
            if (payment.getThoigianThanhToan() == null) {
                payment.setThoigianThanhToan(LocalDateTime.now());
            }
            if (payment.getPhuongThucThanhToan() == null || payment.getPhuongThucThanhToan().isBlank()) {
                payment.setPhuongThucThanhToan("THUONG");
            }
            String code = payment.getTransactionCode();
            if (code == null || code.isBlank() || code.startsWith("CF-")) {
                payment.setTransactionCode("THUONG-" + payment.getMaThanhToan() + "-" + System.currentTimeMillis());
            }
            trangThaiThanhToanRepository.save(payment);
        }
        donHang.setTrangThai("ĐÃ THANH TOÁN");
        donHangRepository.save(donHang);
        taoHoaDon(donHang);
        odooHookService.fireChangedAsync(donHang.getMaDonHang());
    }

    /**
     * Kiểm tra trạng thái có hợp lệ không
     */
    private boolean isValidStatus(String status) {
        return "CHỜ THANH TOÁN".equals(status)
                || "ĐÃ THANH TOÁN".equals(status)
                || "ĐÃ HỦY".equals(status);
    }

    /**
     * Kiểm tra chuyển đổi trạng thái có hợp lệ không
     * Các chuyển đổi hợp lệ:
     * - CHỜ THANH TOÁN → ĐÃ THANH TOÁN
     * - CHỜ THANH TOÁN → ĐÃ HỦY
     * - ĐÃ THANH TOÁN → ĐÃ HỦY (hoàn tiền)
     * - ĐÃ HỦY → CHỜ THANH TOÁN (khôi phục)
     */
    private boolean isValidStateTransition(String currentStatus, String newStatus) {
        // Nếu trạng thái mới giống trạng thái hiện tại, không làm gì
        if (currentStatus.equals(newStatus)) {
            return false;
        }

        // CHỜ THANH TOÁN có thể chuyển thành ĐÃ THANH TOÁN hoặc ĐÃ HỦY
        if ("CHỜ THANH TOÁN".equals(currentStatus)) {
            return "ĐÃ THANH TOÁN".equals(newStatus) || "ĐÃ HỦY".equals(newStatus);
        }

        // ĐÃ THANH TOÁN chỉ có thể chuyển thành ĐÃ HỦY (hoàn tiền)
        if ("ĐÃ THANH TOÁN".equals(currentStatus)) {
            return "ĐÃ HỦY".equals(newStatus);
        }

        // ĐÃ HỦY chỉ có thể chuyển thành CHỜ THANH TOÁN (khôi phục)
        if ("ĐÃ HỦY".equals(currentStatus)) {
            return "CHỜ THANH TOÁN".equals(newStatus);
        }

        return false;
    }

    /**
     * Hủy đơn hàng với các quy tắc kinh doanh
     * Quy tắc:
     * - Không thể hủy đơn hàng đã có hành khách check-in
     * - Không thể hủy đơn hàng sau khi chuyến bay đã khởi hành
     * - Không thể hủy đơn hàng đã ở trạng thái ĐÃ HỦY
     * - Cập nhật tất cả DatCho sang trạng thái CANCELLED
     */
    @Auditable(action = "HỦY_ĐƠN_HÀNG", table = "donhang", paramName = "id",
               description = "Hủy đơn hàng và tạo yêu cầu hoàn tiền")
    @CacheEvict(value = { "thongKeTongQuan", "doanhThuTheoNgay", "thongKeNgay" }, allEntries = true)
    @Transactional
    public DonHangResponse huyDonHang(int id, HuyDonHangRequest request) {
        // Bước 1: Tìm đơn hàng theo ID
        DonHang donHang = donHangRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng với ID: " + id));

        // Bước 2: Kiểm tra đơn hàng đã bị hủy chưa
        if ("ĐÃ HỦY".equals(donHang.getTrangThai())) {
            throw new IllegalArgumentException("Đơn hàng đã ở trạng thái ĐÃ HỦY");
        }

        // Bước 3: Kiểm tra trạng thái check-in của tất cả hành khách
        Set<DatCho> danhSachDatCho = donHang.getDanhSachDatCho();
        if (danhSachDatCho != null && !danhSachDatCho.isEmpty()) {
            for (DatCho datCho : danhSachDatCho) {
                if (datCho.isCheckInStatus()) {
                    throw new IllegalArgumentException("Không thể hủy đơn hàng đã có hành khách check-in");
                }
            }
        }

        // Bước 4: Kiểm tra thời gian khởi hành của chuyến bay
        if (danhSachDatCho != null && !danhSachDatCho.isEmpty()) {
            // Lấy chuyến bay đầu tiên (giả sử tất cả DatCho trong cùng một đơn hàng là cùng
            // một chuyến bay)
            DatCho firstDatCho = danhSachDatCho.iterator().next();
            ChiTietChuyenBay chuyenBay = firstDatCho.getChuyenBay();

            if (chuyenBay != null) {
                // Kiểm tra trạng thái chuyến bay - không hủy nếu đang bay hoặc đã bay
                String trangThaiChuyenBay = chuyenBay.getTrangThai();
                if ("Đang bay".equals(trangThaiChuyenBay) || "Đã bay".equals(trangThaiChuyenBay)) {
                    throw new IllegalArgumentException("Không thể hủy đơn hàng khi chuyến bay đang bay hoặc đã bay");
                }

                // Tính toán thời gian khởi hành dự kiến
                LocalDateTime thoiGianKhoiHanh = LocalDateTime.of(
                        chuyenBay.getNgayDi(),
                        chuyenBay.getGioDi());

                // Kiểm tra nếu chuyến bay đã khởi hành
                LocalDateTime thoiGianHienTai = LocalDateTime.now();
                if (thoiGianHienTai.isAfter(thoiGianKhoiHanh)) {
                    throw new IllegalArgumentException("Không thể hủy đơn hàng sau khi chuyến bay đã khởi hành");
                }
            }
        }

        // Bước 5: Cập nhật ghiChu với lý do hủy
        String ghiChuHienTai = donHang.getGhiChu();
        String lyDoHuy = request.getLyDoHuy();
        if (ghiChuHienTai != null && !ghiChuHienTai.isEmpty()) {
            donHang.setGhiChu(ghiChuHienTai + "\n[Lý do hủy: " + lyDoHuy + "]");
        } else {
            donHang.setGhiChu("[Lý do hủy: " + lyDoHuy + "]");
        }

        // Bước 6: Cập nhật trạng thái đơn hàng sang ĐÃ HỦY
        boolean wasPaid = "ĐÃ THANH TOÁN".equals(donHang.getTrangThai());
        donHang.setTrangThai("ĐÃ HỦY");
        donHangRepository.save(donHang);

        // Bước 7: Cập nhật tất cả DatCho sang trạng thái CANCELLED và tạo bản ghi HoanTien
        TrangThaiThanhToan thanhToan = trangThaiThanhToanRepository
                .findByDonHang_MaDonHang(donHang.getMaDonHang());

        if (danhSachDatCho != null && !danhSachDatCho.isEmpty()) {
            for (DatCho datCho : danhSachDatCho) {
                datCho.setTrangThai("CANCELLED");
                datChoRepository.save(datCho);
            }
        }

        // Tạo HoanTien cho toàn bộ đơn hàng (nếu đã thanh toán)
        if (thanhToan != null && thanhToan.getDaThanhToan() == 'Y') {
            // Tính tổng tiền hoàn cho toàn bộ đơn hàng
            BigDecimal tongTienHoan = BigDecimal.ZERO;
            if (danhSachDatCho != null) {
                for (DatCho dc : danhSachDatCho) {
                    tongTienHoan = tongTienHoan.add(dc.getGiaVe());
                }
            }

            // Tạo một bản ghi HoanTien cho đơn hàng (sử dụng DatCho đầu tiên để lưu thông tin)
            DatCho firstDatCho = danhSachDatCho != null && !danhSachDatCho.isEmpty()
                    ? danhSachDatCho.iterator().next()
                    : null;

            if (firstDatCho != null) {
                HoanTien hoanTien = new HoanTien();
                hoanTien.setDatCho(firstDatCho);
                hoanTien.setTrangThaiThanhToan(thanhToan);
                hoanTien.setSoTienHoan(tongTienHoan);
                hoanTien.setLyDoHoanTien(lyDoHuy);
                hoanTien.setTrangThai("DA_HOAN_TIEN");
                hoanTien.setNgayYeuCau(LocalDateTime.now());
                hoanTien.setNgayHoan(LocalDateTime.now());
                hoanTien.setNguoiXuLy("ADMIN");
                hoanTien.setPhuongThucHoan(thanhToan.getPhuongThucThanhToan());
                hoanTien.setTaiKhoanHoan(firstDatCho.getHanhKhach().getEmail());
                hoanTienRepository.save(hoanTien);

                // Cập nhật trạng thái thanh toán thành R (Refunded)
                thanhToan.setDaThanhToan('R');
                trangThaiThanhToanRepository.save(thanhToan);
            }
        }
        if (wasPaid || (thanhToan != null && thanhToan.getDaThanhToan() == 'R')) {
            odooHookService.fireChangedAsync(id);
        }

        // Map và trả về response
        return mapToResponse(donHang);
    }

    /**
     * Lấy danh sách đơn hàng đã xóa mềm với bộ lọc và sắp xếp
     */
    public List<DonHangResponse> getDeletedDonHang(
            String trangThai,
            String email,
            String soDienThoai,
            String pnr,
            LocalDateTime tuNgay,
            LocalDateTime denNgay,
            BigDecimal tuGia,
            BigDecimal denGia,
            String sort) {
        // Create specification for filtering
        Specification<DonHang> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Only get deleted records (da_xoa = true)
            predicates.add(cb.equal(root.get("daXoa"), true));

            // Filter by status (trạng thái)
            if (trangThai != null && !trangThai.isEmpty()) {
                predicates.add(cb.equal(root.get("trangThai"), trangThai));
            }

            // Filter by email (case-insensitive)
            if (email != null && !email.isEmpty()) {
                predicates.add(cb.like(cb.lower(root.get("emailNguoiDat")), "%" + email.toLowerCase() + "%"));
            }

            // Filter by phone number
            if (soDienThoai != null && !soDienThoai.isEmpty()) {
                predicates.add(cb.like(root.get("soDienThoaiNguoiDat"), "%" + soDienThoai + "%"));
            }

            // Filter by PNR (case-insensitive)
            if (pnr != null && !pnr.isEmpty()) {
                predicates.add(cb.like(cb.lower(root.get("pnr")), "%" + pnr.toLowerCase() + "%"));
            }

            // Filter by date range
            if (tuNgay != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("ngayDat"), tuNgay));
            }
            if (denNgay != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("ngayDat"), denNgay));
            }

            // Filter by price range
            if (tuGia != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("tongGia"), tuGia));
            }
            if (denGia != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("tongGia"), denGia));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        // Apply sorting
        List<DonHang> deletedOrders;
        if (sort != null && !sort.isEmpty()) {
            org.springframework.data.domain.Sort sortOption = createSortOption(sort);
            deletedOrders = donHangRepository.findAll(spec, sortOption);
        } else {
            // Default sort by order date descending
            deletedOrders = donHangRepository.findAll(
                    spec,
                    org.springframework.data.domain.Sort.by(
                            org.springframework.data.domain.Sort.Direction.DESC,
                            "ngayDat"));
        }
        return deletedOrders.stream()
                .map(this::mapToResponse)
                .toList();
    }

    /**
     * Khôi phục đơn hàng đã xóa mềm
     * Quy tắc:
     * - Chỉ khôi phục được đơn hàng đã bị xóa (da_xoa = true)
     * - Xóa các cờ da_xoa và deleted_at
     */
    @Transactional
    public void restoreDonHang(int id) {
        // Bước 1: Kiểm tra đơn hàng có bị xóa không
        DonHang donHang = donHangRepository.findDeletedById(id)
                .orElseThrow(() -> new IllegalArgumentException("Đơn hàng chưa bị xóa hoặc không tồn tại"));

        // Bước 2: Kiểm tra đơn hàng đã bị xóa chưa
        if (donHang.getDaXoa() == null || !donHang.getDaXoa()) {
            throw new IllegalArgumentException("Đơn hàng chưa bị xóa");
        }

        // Bước 3: Khôi phục đơn hàng bằng cách xóa cờ soft delete
        donHangRepository.restoreById(id);
    }

    /**
     * Xóa mềm đơn hàng
     */
    @Transactional
    public void softDeleteDonHang(int id) {
        DonHang donHang = donHangRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng với ID: " + id));

        // Không thể xóa đơn hàng đã thanh toán
        if ("ĐÃ THANH TOÁN".equals(donHang.getTrangThai())) {
            throw new IllegalArgumentException("Không thể xóa đơn hàng đã thanh toán");
        }

        donHangRepository.delete(donHang);
    }

    // ==================== BATCH OPERATIONS METHODS ====================

    /**
     * Duyệt thanh toán hàng loạt cho nhiều đơn hàng
     * Chỉ duyệt các đơn hàng có trạng thái CHỜ THANH TOÁN
     * Validate trạng thái chuyến bay (không duyệt nếu đã bay hoặc đang bay)
     *
     * @param maDonHangs Danh sách mã đơn hàng cần duyệt
     * @return Map chứa kết quả (successCount, failedCount, errors)
     */
    @Auditable(action = "DUYỆT_THANH_TOÁN_HÀNG_LOẠT", table = "donhang",
               description = "Duyệt thanh toán hàng loạt cho nhiều đơn hàng")
    @CacheEvict(value = { "thongKeTongQuan", "doanhThuTheoNgay", "thongKeNgay" }, allEntries = true)
    @Transactional
    public java.util.Map<String, Object> batchApprovePayment(java.util.List<Integer> maDonHangs) {
        java.util.Map<String, Object> result = new java.util.HashMap<>();
        java.util.List<String> errors = new java.util.ArrayList<>();
        int successCount = 0;
        int failedCount = 0;

        // Khóa theo cùng thứ tự với tác vụ hủy đơn hết hạn.
        for (Integer maDonHang : maDonHangs.stream().sorted(Comparator.nullsLast(Integer::compareTo)).toList()) {
            try {
                DonHang donHang = findForStatusChange(maDonHang).orElse(null);

                if (donHang == null) {
                    errors.add("Đơn hàng #" + maDonHang + ": Không tìm thấy");
                    failedCount++;
                    continue;
                }

                // Chỉ duyệt đơn hàng chờ thanh toán
                if (!"CHỜ THANH TOÁN".equals(donHang.getTrangThai())) {
                    errors.add("Đơn hàng #" + maDonHang + ": Không phải trạng thái chờ thanh toán");
                    failedCount++;
                    continue;
                }

                // Kiểm tra trạng thái chuyến bay
                Set<DatCho> danhSachDatCho = donHang.getDanhSachDatCho();
                boolean shouldSkip = false;
                if (danhSachDatCho != null && !danhSachDatCho.isEmpty()) {
                    for (DatCho datCho : danhSachDatCho) {
                        ChiTietChuyenBay chuyenBay = datCho.getChuyenBay();
                        if (chuyenBay != null) {
                            String trangThaiChuyenBay = chuyenBay.getTrangThai();
                            if ("Đang bay".equals(trangThaiChuyenBay) || "Đã bay".equals(trangThaiChuyenBay)) {
                                errors.add("Đơn hàng #" + maDonHang
                                        + ": Chuyến bay đã bay hoặc đang bay, không thể duyệt thanh toán");
                                failedCount++;
                                shouldSkip = true;
                                break;
                            }
                        }
                    }
                    if (shouldSkip) {
                        continue;
                    }
                }

                approvePayment(donHang);
                successCount++;

            } catch (Exception e) {
                errors.add("Đơn hàng #" + maDonHang + ": " + e.getMessage());
                failedCount++;
            }
        }

        result.put("successCount", successCount);
        result.put("failedCount", failedCount);
        result.put("errors", errors);
        return result;
    }

    /**
     * Hoàn tiền hàng loạt cho nhiều đơn hàng
     * Chỉ hoàn tiền các đơn hàng có trạng thái ĐÃ THANH TOÁN
     * Validate trạng thái chuyến bay (không hoàn tiền nếu đã bay hoặc đang bay)
     *
     * @param maDonHangs   Danh sách mã đơn hàng cần hoàn tiền
     * @param lyDoHoanTien Lý do hoàn tiền
     * @return Map chứa kết quả (successCount, failedCount, errors)
     */
    @Auditable(action = "HOÀN_TIỀN_HÀNG_LOẠT", table = "donhang",
               description = "Hoàn tiền hàng loạt cho nhiều đơn hàng")
    @CacheEvict(value = { "thongKeTongQuan", "doanhThuTheoNgay", "thongKeNgay" }, allEntries = true)
    @Transactional
    public java.util.Map<String, Object> batchRefund(java.util.List<Integer> maDonHangs, String lyDoHoanTien) {
        java.util.Map<String, Object> result = new java.util.HashMap<>();
        java.util.List<String> errors = new java.util.ArrayList<>();
        int successCount = 0;
        int failedCount = 0;

        for (Integer maDonHang : maDonHangs) {
            try {
                DonHang donHang = donHangRepository.findById(maDonHang)
                        .orElse(null);

                if (donHang == null) {
                    errors.add("Đơn hàng #" + maDonHang + ": Không tìm thấy");
                    failedCount++;
                    continue;
                }

                // Chỉ hoàn tiền đơn hàng đã thanh toán
                if (!"ĐÃ THANH TOÁN".equals(donHang.getTrangThai())) {
                    errors.add("Đơn hàng #" + maDonHang + ": Không phải trạng thái đã thanh toán");
                    failedCount++;
                    continue;
                }

                // Kiểm tra trạng thái chuyến bay
                Set<DatCho> danhSachDatCho = donHang.getDanhSachDatCho();
                boolean shouldSkip = false;
                if (danhSachDatCho != null && !danhSachDatCho.isEmpty()) {
                    for (DatCho datCho : danhSachDatCho) {
                        ChiTietChuyenBay chuyenBay = datCho.getChuyenBay();
                        if (chuyenBay != null) {
                            String trangThaiChuyenBay = chuyenBay.getTrangThai();
                            if ("Đang bay".equals(trangThaiChuyenBay) || "Đã bay".equals(trangThaiChuyenBay)) {
                                errors.add("Đơn hàng #" + maDonHang
                                        + ": Chuyến bay đã bay hoặc đang bay, không thể hoàn tiền");
                                failedCount++;
                                shouldSkip = true;
                                break;
                            }
                        }
                    }
                    if (shouldSkip) {
                        continue;
                    }
                }

                // Cập nhật ghiChu với lý do hoàn tiền
                String ghiChuHienTai = donHang.getGhiChu();
                if (ghiChuHienTai != null && !ghiChuHienTai.isEmpty()) {
                    donHang.setGhiChu(ghiChuHienTai + "\n[Lý do hoàn tiền: " + lyDoHoanTien + "]");
                } else {
                    donHang.setGhiChu("[Lý do hoàn tiền: " + lyDoHoanTien + "]");
                }

                // Cập nhật trạng thái đơn hàng sang ĐÃ HỦY
                donHang.setTrangThai("ĐÃ HỦY");
                donHangRepository.save(donHang);

                // Cập nhật tất cả DatCho sang trạng thái CANCELLED và tạo bản ghi HoanTien
                if (danhSachDatCho != null && !danhSachDatCho.isEmpty()) {
                    for (DatCho datCho : danhSachDatCho) {
                        datCho.setTrangThai("CANCELLED");
                        datChoRepository.save(datCho);
                    }
                }

                // Lấy thông tin thanh toán từ đơn hàng
                TrangThaiThanhToan thanhToan = trangThaiThanhToanRepository
                        .findByDonHang_MaDonHang(donHang.getMaDonHang());

                if (thanhToan != null && thanhToan.getDaThanhToan() == 'Y') {
                    // Tính tổng tiền hoàn cho toàn bộ đơn hàng
                    BigDecimal tongTienHoan = BigDecimal.ZERO;
                    if (danhSachDatCho != null) {
                        for (DatCho dc : danhSachDatCho) {
                            tongTienHoan = tongTienHoan.add(dc.getGiaVe());
                        }
                    }

                    // Tạo một bản ghi HoanTien cho đơn hàng
                    DatCho firstDatCho = danhSachDatCho != null && !danhSachDatCho.isEmpty()
                            ? danhSachDatCho.iterator().next()
                            : null;

                    if (firstDatCho != null) {
                        HoanTien hoanTien = new HoanTien();
                        hoanTien.setDatCho(firstDatCho);
                        hoanTien.setTrangThaiThanhToan(thanhToan);
                        hoanTien.setSoTienHoan(tongTienHoan);
                        hoanTien.setLyDoHoanTien(lyDoHoanTien);
                        hoanTien.setTrangThai("DA_HOAN_TIEN");
                        hoanTien.setNgayYeuCau(LocalDateTime.now());
                        hoanTien.setNgayHoan(LocalDateTime.now());
                        hoanTien.setNguoiXuLy("ADMIN");
                        hoanTien.setPhuongThucHoan(thanhToan.getPhuongThucThanhToan());
                        hoanTien.setTaiKhoanHoan(firstDatCho.getHanhKhach().getEmail());
                        hoanTienRepository.save(hoanTien);

                        // Cập nhật trạng thái thanh toán thành R (Refunded)
                        thanhToan.setDaThanhToan('R');
                        trangThaiThanhToanRepository.save(thanhToan);
                    }
                }

                odooHookService.fireChangedAsync(maDonHang);
                successCount++;

            } catch (Exception e) {
                errors.add("Đơn hàng #" + maDonHang + ": " + e.getMessage());
                failedCount++;
            }
        }

        result.put("successCount", successCount);
        result.put("failedCount", failedCount);
        result.put("errors", errors);
        return result;
    }

    // ==================== HELPER METHODS ====================

    /**
     * Tạo hóa đơn cho đơn hàng khi xác nhận thanh toán
     * Public method để service thanh toán gọi tới
     *
     * @param donHang Đơn hàng cần tạo hóa đơn
     * @return HoaDon đã tạo
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public HoaDon taoHoaDon(DonHang donHang) {
        // Kiểm tra xem đã có hóa đơn cho đơn hàng này chưa
        List<HoaDon> existingHoaDon = hoaDonRepository.findByDonHang_MaDonHang(donHang.getMaDonHang());
        if (!existingHoaDon.isEmpty()) {
            // Đã có hóa đơn, không tạo mới
            return existingHoaDon.get(0);
        }

        // Tạo số hóa đơn theo pattern: HD{YYYY}{NNNN}
        int currentYear = Year.now().getValue();
        long countInYear = hoaDonRepository.countHoaDonInCurrentYear();
        String soHoaDon = String.format("HD%d%04d", currentYear, countInYear + 1);

        // Tính toán tiền
        BigDecimal tongTien = donHang.getTongGia() != null ? donHang.getTongGia() : BigDecimal.ZERO;
        BigDecimal thueVAT = tongTien.multiply(BigDecimal.valueOf(0.1)); // 10% VAT
        BigDecimal tongThanhToan = tongTien.add(thueVAT);

        // Tạo hóa đơn
        HoaDon hoaDon = new HoaDon();
        hoaDon.setDonHang(donHang);
        hoaDon.setSoHoaDon(soHoaDon);
        hoaDon.setNgayLap(LocalDateTime.now());
        hoaDon.setNgayHachToan(LocalDate.now());
        hoaDon.setTongTien(tongTien);
        hoaDon.setThueVAT(thueVAT);
        hoaDon.setTongThanhToan(tongThanhToan);
        hoaDon.setTrangThai("DA_PHAT_HANH");
        hoaDon.setNguoiLap("ADMIN");

        try {
            return hoaDonRepository.save(hoaDon);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            // Race condition: another thread created the invoice concurrently
            List<HoaDon> retryFind = hoaDonRepository.findByDonHang_MaDonHang(donHang.getMaDonHang());
            if (!retryFind.isEmpty()) {
                return retryFind.get(0);
            }
            throw e;
        }
    }

    /**
     * Mapper từ DonHang entity sang DonHangResponse DTO
     */
    private DonHangResponse mapToResponse(DonHang donHang) {
        DonHangResponse response = new DonHangResponse();
        response.setMaDonHang(donHang.getMaDonHang());
        response.setPnr(donHang.getPnr());
        response.setHanhKhachNguoiDat(donHang.getHanhKhachNguoiDat());
        response.setNgayDat(donHang.getNgayDat());
        response.setTongGia(donHang.getTongGia());
        response.setTrangThai(donHang.getTrangThai());
        response.setEmailNguoiDat(donHang.getEmailNguoiDat());
        response.setSoDienThoaiNguoiDat(donHang.getSoDienThoaiNguoiDat());
        response.setCreatedAt(donHang.getCreatedAt());
        response.setUpdatedAt(donHang.getUpdatedAt());
        return response;
    }

    /**
     * Mapper từ DonHang entity sang DonHangDetailResponse DTO
     */
    private DonHangDetailResponse mapToDetailResponse(DonHang donHang) {
        DonHangDetailResponse response = new DonHangDetailResponse();
        response.setMaDonHang(donHang.getMaDonHang());
        response.setPnr(donHang.getPnr());
        response.setHanhKhachNguoiDat(donHang.getHanhKhachNguoiDat());
        response.setNgayDat(donHang.getNgayDat());
        response.setTongGia(donHang.getTongGia());
        response.setTrangThai(donHang.getTrangThai());
        response.setEmailNguoiDat(donHang.getEmailNguoiDat());
        response.setSoDienThoaiNguoiDat(donHang.getSoDienThoaiNguoiDat());
        response.setGhiChu(donHang.getGhiChu());
        response.setCreatedAt(donHang.getCreatedAt());
        response.setUpdatedAt(donHang.getUpdatedAt());
        response.setDanhSachDatCho(donHang.getDanhSachDatCho());
        return response;
    }
}
