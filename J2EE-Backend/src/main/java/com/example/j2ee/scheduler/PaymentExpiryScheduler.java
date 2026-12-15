package com.example.j2ee.scheduler;

import com.example.j2ee.model.ChiTietGhe;
import com.example.j2ee.model.DatCho;
import com.example.j2ee.model.DonHang;
import com.example.j2ee.model.GheDaDat;
import com.example.j2ee.model.TrangThaiThanhToan;
import com.example.j2ee.repository.DatChoRepository;
import com.example.j2ee.repository.DonHangRepository;
import com.example.j2ee.repository.GheDaDatRepository;
import com.example.j2ee.repository.TrangThaiThanhToanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentExpiryScheduler {

    private final TrangThaiThanhToanRepository trangThaiThanhToanRepository;
    private final DonHangRepository donHangRepository;
    private final DatChoRepository datChoRepository;
    private final GheDaDatRepository gheDaDatRepository;

    @Scheduled(fixedRate = 60000)
    @Transactional
    public void cancelExpiredPayments() {
        Date today = Date.valueOf(LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")));
        for (int orderId : trangThaiThanhToanRepository.findExpiredOrderIds(today)) {
            // Có thể nhân viên vừa duyệt đơn sau khi truy vấn danh sách hết hạn.
            DonHang order = donHangRepository.findByIdForPaymentUpdate(orderId).orElse(null);
            if (order == null || !"CHỜ THANH TOÁN".equals(order.getTrangThai())) {
                continue;
            }
            TrangThaiThanhToan payment = order.getTrangThaiThanhToan();
            if (payment != null && payment.getDaThanhToan() == 'N'
                    && payment.getNgayHetHan() != null && payment.getNgayHetHan().before(today)) {
                cancelExpiredPayment(order, payment);
            }
        }
    }

    private void cancelExpiredPayment(DonHang donHang, TrangThaiThanhToan thanhToan) {
        thanhToan.setDaThanhToan('H');
        thanhToan.setTrangThai("CANCELLED");
        trangThaiThanhToanRepository.save(thanhToan);

        donHang.setTrangThai("ĐÃ HỦY");
        donHangRepository.save(donHang);

        List<DatCho> danhSachDatCho = datChoRepository.findByDonHang_MaDonHang(donHang.getMaDonHang());
        for (DatCho datCho : danhSachDatCho) {
            datCho.setTrangThai("CANCELLED");
            datChoRepository.save(datCho);

            ChiTietGhe ghe = datCho.getChiTietGhe();
            if (ghe != null) {
                List<GheDaDat> gheDaDatList = gheDaDatRepository
                        .findByDatCho_MaDatCho(datCho.getMaDatCho());
                for (GheDaDat gheDaDat : gheDaDatList) {
                    gheDaDatRepository.delete(gheDaDat);
                }
            }
        }

        log.info("Đã hủy đơn hết hạn PNR={}, maThanhToan={}", donHang.getPnr(), thanhToan.getMaThanhToan());
    }
}
