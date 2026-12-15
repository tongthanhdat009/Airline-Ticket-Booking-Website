package com.example.j2ee.scheduler;

import com.example.j2ee.model.DonHang;
import com.example.j2ee.model.TrangThaiThanhToan;
import com.example.j2ee.repository.DatChoRepository;
import com.example.j2ee.repository.DonHangRepository;
import com.example.j2ee.repository.GheDaDatRepository;
import com.example.j2ee.repository.TrangThaiThanhToanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.Date;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentExpirySchedulerTest {
    @Mock TrangThaiThanhToanRepository payments;
    @Mock DonHangRepository orders;
    @Mock DatChoRepository bookings;
    @Mock GheDaDatRepository seats;
    private final DonHang order = new DonHang();
    private final TrangThaiThanhToan payment = new TrangThaiThanhToan();
    private PaymentExpiryScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new PaymentExpiryScheduler(payments, orders, bookings, seats);
        order.setMaDonHang(42);
        order.setTrangThaiThanhToan(payment);
        payment.setDonHang(order);
        payment.setDaThanhToan('N');
        payment.setNgayHetHan(Date.valueOf("2020-01-01"));
        when(payments.findExpiredOrderIds(any())).thenReturn(List.of(42));
        when(orders.findByIdForPaymentUpdate(42)).thenReturn(Optional.of(order));
    }

    @Test
    void preservesPreviouslyApprovedOrderWithStalePendingFlag() {
        order.setTrangThai("ĐÃ THANH TOÁN");

        scheduler.cancelExpiredPayments();

        assertEquals("ĐÃ THANH TOÁN", order.getTrangThai());
        verify(payments, never()).save(any());
        verifyNoInteractions(bookings, seats);
    }

    @Test
    void skipsPaymentCapturedAfterCandidateSelection() {
        payment.setDaThanhToan('Y');

        scheduler.cancelExpiredPayments();

        assertEquals('Y', payment.getDaThanhToan());
        verify(orders, never()).save(any());
        verifyNoInteractions(bookings, seats);
    }

    @Test
    void cancelsExpiredUnpaidOrderOnce() {
        scheduler.cancelExpiredPayments();
        scheduler.cancelExpiredPayments();

        assertEquals('H', payment.getDaThanhToan());
        assertEquals("CANCELLED", payment.getTrangThai());
        assertEquals("ĐÃ HỦY", order.getTrangThai());
        verify(payments).save(payment);
        verify(bookings).findByDonHang_MaDonHang(42);
    }
}
