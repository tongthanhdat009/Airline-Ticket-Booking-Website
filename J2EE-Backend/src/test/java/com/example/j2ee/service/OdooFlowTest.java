package com.example.j2ee.service;

import com.example.j2ee.model.*;
import com.example.j2ee.repository.DonHangRepository;
import com.example.j2ee.repository.HoanTienRepository;
import com.example.j2ee.repository.OdooSyncLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OdooFlowTest {
    @Mock DonHangRepository orders;
    @Mock HoanTienRepository refunds;
    @Mock OdooSyncLogRepository logs;
    @Mock HttpClient http;

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<OdooSyncLog> saved = new ArrayList<>();
    private final DonHang order = new DonHang();
    private final TrangThaiThanhToan payment = new TrangThaiThanhToan();
    private OdooExportService exports;
    private OdooSyncLogService sync;

    @BeforeEach
    void setup() {
        exports = new OdooExportService(orders, refunds);
        sync = new OdooSyncLogService(logs, new OdooChannelClient(http), exports);
        ReflectionTestUtils.setField(sync, "channelKey", "mock-channel");
        ReflectionTestUtils.setField(sync, "directUrl", "https://odoo.invalid");
        ReflectionTestUtils.setField(sync, "connectorUrl", "https://connector.invalid");
        order.setPnr("ABC123");
        order.setMaDonHang(7);
        order.setEmailNguoiDat("private@example.invalid");
        order.setNgayDat(LocalDateTime.of(2026, 10, 24, 11, 32));
        order.setTongGia(BigDecimal.valueOf(1633000));
        payment.setSoTien(order.getTongGia());
        payment.setDaThanhToan('Y');
        payment.setPhuongThucThanhToan("THUONG");
        payment.setTransactionCode("THUONG-45");
        order.setTrangThaiThanhToan(payment);
        DatCho seat = new DatCho();
        seat.setGiaVe(BigDecimal.valueOf(1000000));
        DatChoDichVu meal = new DatChoDichVu();
        meal.setId(new DatChoDichVuId(2, 5));
        meal.setSoLuong(2);
        meal.setDonGia(BigDecimal.valueOf(75000));
        seat.setDanhSachDichVu(Set.of(meal));
        KhuyenMaiDatCho coupon = new KhuyenMaiDatCho();
        coupon.setSoTienGiam(BigDecimal.valueOf(100000));
        seat.setDanhSachKhuyenMai(Set.of(coupon));
        order.setDanhSachDatCho(Set.of(seat));
    }

    private void refund(long amount) {
        payment.setDaThanhToan('R');
        var refund = mock(HoanTienRepository.OrderRefund.class);
        when(refund.getOrderId()).thenReturn(7);
        when(refund.getAmount()).thenReturn(BigDecimal.valueOf(amount));
        when(refunds.completedByOrder(List.of(7))).thenReturn(List.of(refund));
    }

    @Test
    void snapshotPageIncludesFeesAndActualRefundOnly() throws Exception {
        when(orders.findIdsAfter(6, Pageable.ofSize(2))).thenReturn(List.of(7, 9));
        when(orders.findByMaDonHangInOrderByMaDonHangAsc(List.of(7))).thenReturn(List.of(order));
        refund(375000);
        var actual = mapper.valueToTree(exports.snapshots(6, 1));
        assertEquals(mapper.readTree("""
                {"items":[{"id":7,"external_id":"ABC123","ordered_at":"2026-10-24T11:32:00+07:00",
                 "status":"partial_refund","gross":1583000,"discount":100000,"services":150000,
                 "paid":1633000,"refunded":375000,"payment_method":"THUONG","transaction_id":"THUONG-45"}],
                 "has_more":true}
                """), mapper.readTree(actual.toString()));
    }

    @Test
    void noGuestConfirmationCodeOrUncollectedAmount() {
        payment.setTransactionCode("CF-private");
        payment.setDaThanhToan('N');
        var pending = OdooOrder.from(order, 0).snapshot();
        assertEquals("pending", pending.status());
        assertEquals(0, pending.paid());
        assertEquals("", pending.transactionId());
        payment.setDaThanhToan('H');
        assertEquals("cancelled", OdooOrder.from(order, 0).snapshot().status());
        payment.setDaThanhToan('Y');
        assertEquals("AIRLINE-ABC123", OdooOrder.from(order, 0).snapshot().transactionId());
    }

    private void setupSync() {
        when(orders.findByMaDonHangInOrderByMaDonHangAsc(List.of(7))).thenReturn(List.of(order));
        when(logs.save(any())).thenAnswer(invocation -> {
            OdooSyncLog log = invocation.getArgument(0);
            saved.add(log);
            return log;
        });
    }

    private HttpResponse<String> response(int status, String body) {
        HttpResponse<String> response = mock();
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }

    @Test
    void retryAfter503SendsNetTicketsAndServicesThenReportsPaymentOnce() throws Exception {
        setupSync();
        var unavailable = response(503, "unavailable");
        var accepted = response(201, "{\"success\":true}");
        var report = response(200, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenReturn(unavailable).thenReturn(accepted).thenReturn(report);
        sync.syncOrder(7);
        assertEquals(1, saved.size());
        OdooSyncLog failed = saved.getFirst();
        assertEquals(503, failed.getHttpStatus());
        assertFalse(failed.isSuccess());
        var items = mapper.readTree(failed.getRequestPayload()).get("items");
        assertEquals(1483000, items.get(0).get("price_vnd").asLong());
        assertEquals("SVC-5", items.get(1).get("sku").asText());
        assertEquals(2, items.get(1).get("qty").asInt());
        assertEquals(75000, items.get(1).get("price_vnd").asLong());
        failed.setRequestPayload(null);
        failed.setEndpoint("https://obsolete.invalid");
        when(logs.searchLogs(eq("ABC123"), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(failed)));
        assertEquals(true, sync.retry("ABC123").get("ok"));
        assertEquals(3, saved.size());
        assertEquals(1, saved.get(1).getRetryCount());
        assertEquals(items, mapper.readTree(saved.get(1).getRequestPayload()).get("items"));
        assertEquals("https://odoo.invalid/api/v1/channel/order_push", saved.get(1).getEndpoint());
        assertTrue(saved.get(2).getEndpoint().endsWith("/reconcile"));
        var reconciled = mapper.readTree(saved.get(2).getRequestPayload());
        assertEquals("THUONG-45", reconciled.get("transaction_ref").asText());
        assertEquals(1633000, reconciled.get("amount").asLong());
        verify(http, times(3)).send(argThat((HttpRequest req) ->
                req.headers().firstValue("X-Channel-Key").orElse("").equals("mock-channel")), any());
    }

    @Test
    void paymentMismatchRemainsVisibleAndCannotTriggerAutoInvoice() {
        setupSync();
        payment.setSoTien(BigDecimal.valueOf(1500000));
        var snapshot = exports.order(7).snapshot();
        assertEquals(1583000, snapshot.gross());
        assertEquals(1500000, snapshot.paid());
        sync.syncOrder(7);
        assertEquals("AMOUNT_MISMATCH", saved.getFirst().getErrorCode());
        verifyNoInteractions(http);
    }

    @Test
    void retryOfReconciliationOnlyDoesNotPushOrderAgain() throws Exception {
        setupSync();
        ReflectionTestUtils.setField(sync, "secret", "legacy-webhook");
        var pushed = response(201, "{\"success\":true}");
        var failed = response(503, "{}");
        var accepted = response(200, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenReturn(pushed).thenReturn(failed).thenReturn(accepted);
        sync.syncOrder(7);
        when(logs.searchLogs(eq("ABC123"), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(saved.getLast())));
        assertEquals(true, sync.retry("ABC123").get("ok"));
        assertEquals(List.of("direct", "reconcile", "reconcile"),
                saved.stream().map(OdooSyncLog::getTarget).toList());
        assertEquals(saved.get(1).getRequestPayload(), saved.getLast().getRequestPayload());
    }

    @Test
    void connectorOnlyUsesSignatureAndRejectsHttpFailure() throws Exception {
        setupSync();
        ReflectionTestUtils.setField(sync, "channelKey", "");
        ReflectionTestUtils.setField(sync, "secret", "mock-webhook");
        var response = response(503, "{}");
        when(http.<String>send(any(), any())).thenReturn(response);
        sync.syncOrder(7);
        assertFalse(saved.getFirst().isSuccess());
        assertEquals(503, saved.getFirst().getHttpStatus());
        var payload = mapper.readTree(saved.getFirst().getRequestPayload()).get("order");
        assertEquals(100000, payload.get("discount_vnd").asLong());
        assertEquals(1633000, payload.get("paid_vnd").asLong());
        verify(http).send(argThat((HttpRequest req) -> req.headers().firstValue("X-Signature").isPresent()
                && req.headers().firstValue("X-Channel-Key").isEmpty()), any());
    }

    @Test
    void partialRefundNeverReversesWholeInvoice() {
        setupSync();
        refund(150000);
        sync.syncOrder(7);
        assertEquals("PARTIAL_REFUND", saved.getFirst().getErrorCode());
        verifyNoInteractions(http);
    }

    @Test
    void fullRefundUsesPostedInvoiceAndRequestsDraftCredit() throws Exception {
        setupSync();
        refund(1633000);
        var posted = response(200, """
                {"success":true,"data":{"currency":"VND","stage":"paid",
                 "invoices":[{"state":"posted","amount_total":1633000,"name":"INV/3"}]}}
                """);
        var accepted = response(202, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenReturn(posted).thenReturn(accepted);
        sync.syncOrder(7);
        var result = saved.getFirst();
        assertTrue(result.isSuccess());
        assertTrue(result.getEndpoint().endsWith("/order/ABC123/refund"));
        assertEquals("INV/3", mapper.readTree(result.getRequestPayload()).get("invoice").asText());
        assertFalse(mapper.readTree(result.getRequestPayload()).get("post").asBoolean());
    }

    @Test
    void cancellationDoesNotReportOdooErrorAsSuccess() throws Exception {
        setupSync();
        order.setTrangThai("ĐÃ HỦY");
        var failed = response(200, "{\"success\":false}");
        when(http.<String>send(any(), any())).thenReturn(failed);
        sync.syncOrder(7);
        assertTrue(saved.getFirst().getEndpoint().endsWith("/order/ABC123/cancel"));
        assertFalse(saved.getFirst().isSuccess());
    }

    @Test
    void cancellation404DuringPushIsReplayedBeforeReportingPayment() throws Exception {
        setupSync();
        var pushed = response(201, "{\"success\":true}");
        var notFound = response(404, "{}");
        var cancelled = response(200, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenAnswer(invocation -> {
            order.setTrangThai("ĐÃ HỦY");
            sync.syncOrder(7);
            return pushed;
        }).thenReturn(notFound).thenReturn(cancelled);

        sync.syncOrder(7);

        assertEquals(List.of("cancel", "direct", "cancel"), saved.stream().map(OdooSyncLog::getTarget).toList());
        assertEquals(404, saved.getFirst().getHttpStatus());
        assertTrue(saved.getLast().isSuccess());
        assertTrue(saved.getLast().getEndpoint().endsWith("/order/ABC123/cancel"));
    }

    @Test
    void lostPushResponseStillChecksForCompletedRefund() throws Exception {
        setupSync();
        var posted = response(200, """
                {"success":true,"data":{"currency":"VND","stage":"paid",
                 "invoices":[{"state":"posted","amount_total":1633000,"name":"INV/3"}]}}
                """);
        var accepted = response(202, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenAnswer(invocation -> {
            refund(1633000);
            throw new IOException("lost response");
        }).thenReturn(posted).thenReturn(accepted);

        sync.syncOrder(7);

        assertEquals("CONNECTION_ERROR", saved.getFirst().getErrorCode());
        assertTrue(saved.getLast().getEndpoint().endsWith("/order/ABC123/refund"));
        assertTrue(saved.getLast().isSuccess());
    }

    @Test
    void lateReconciliationDoesNotHideFailedCancellationFromRetry() throws Exception {
        setupSync();
        order.setTrangThai("ĐÃ HỦY");
        var notFound = response(404, "{}");
        var cancelled = response(200, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenReturn(notFound).thenReturn(cancelled);
        sync.syncOrder(7);
        sync.log("ABC123", 7, "reconcile", "/reconcile", "ABC123", 200, true,
                null, null, null, null, 1, 0);
        when(logs.searchLogs(eq("ABC123"), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(saved.getLast())));
        when(logs.findFirstByMaDonHangAndTargetOrderByMaLogDesc(7, "cancel"))
                .thenAnswer(invocation -> saved.reversed().stream().filter(row -> "cancel".equals(row.getTarget()))
                        .findFirst());

        assertEquals(true, sync.retry("ABC123").get("ok"));
        assertTrue(saved.getLast().getEndpoint().endsWith("/order/ABC123/cancel"));
        assertEquals(1, saved.getLast().getRetryCount());
        assertThrows(IllegalArgumentException.class, () -> sync.retry("ABC123"));
        verify(http, times(2)).send(any(), any());
    }

    @Test
    void completedRefundDuringReconciliationDoesNotCreateAnotherCredit() throws Exception {
        setupSync();
        var pushed = response(201, "{\"success\":true}");
        var reconciled = response(200, "{\"success\":true}");
        var posted = response(200, """
                {"success":true,"data":{"currency":"VND","stage":"paid",
                 "invoices":[{"state":"posted","amount_total":1633000,"name":"INV/3"}]}}
                """);
        var accepted = response(202, "{\"success\":true}");
        when(logs.findFirstByMaDonHangAndTargetOrderByMaLogDesc(7, "refund"))
                .thenAnswer(invocation -> saved.reversed().stream().filter(row -> "refund".equals(row.getTarget()))
                        .findFirst());
        when(http.<String>send(any(), any())).thenReturn(pushed).thenAnswer(invocation -> {
            refund(1633000);
            sync.syncOrder(7);
            return reconciled;
        }).thenReturn(posted).thenReturn(accepted);

        sync.syncOrder(7);
        sync.syncOrder(7);

        assertEquals(List.of("direct", "refund", "reconcile"), saved.stream().map(OdooSyncLog::getTarget).toList());
        verify(http, times(4)).send(any(), any());
    }

    @Test
    void latePushSuccessLetsAdminRetryOnlyUnresolvedReconciliation() throws Exception {
        setupSync();
        var accepted = response(200, "{\"success\":true}");
        when(http.<String>send(any(), any())).thenReturn(accepted);
        var failure = sync.log("ABC123", 7, "reconcile", "/reconcile", "ABC123", 503, false,
                null, null, null, null, 1, 1);
        var pushed = sync.log("ABC123", 7, "direct", "/order_push", "ABC123", 201, true,
                null, null, null, null, 1, 0);
        when(logs.searchLogs(eq("ABC123"), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(pushed)));
        when(logs.findFirstByMaDonHangAndTargetOrderByMaLogDesc(7, "reconcile"))
                .thenReturn(Optional.of(failure));

        assertEquals(true, sync.retry("ABC123").get("ok"));
        assertEquals("reconcile", saved.getLast().getTarget());
        assertEquals(2, saved.getLast().getRetryCount());
        verify(http).send(any(), any());
    }

    @Test
    void unconfiguredChannelNeverClaimsDelivery() {
        ReflectionTestUtils.setField(sync, "channelKey", "");
        sync.syncOrder(7);
        verifyNoInteractions(http, logs);
        when(logs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        assertEquals(false, sync.test().get("ok"));
        verifyNoInteractions(http);
    }
}
