package com.example.j2ee.service;

import com.example.j2ee.model.DonHang;
import com.example.j2ee.model.TrangThaiThanhToan;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class OdooHookService {
    private final ApplicationEventPublisher events;
    private final OdooSyncLogService sync;

    record OrderChanged(int id) {}

    public void firePaidAsync(DonHang order, TrangThaiThanhToan payment) {
        fireChangedAsync(order.getMaDonHang());
    }

    public void fireChangedAsync(int id) {
        events.publishEvent(new OrderChanged(id));
    }

    // Đọc lại sau commit. Không chuyển entity JPA hoặc mã xác nhận sang luồng nền.
    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void onOrderChanged(OrderChanged event) {
        sync.syncOrder(event.id());
    }

    static Map<String, Object> buildDirectPayload(DonHang order) {
        return OdooOrder.from(order, 0).directPayload();
    }
}
