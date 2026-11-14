package com.example.j2ee.service;

import com.example.j2ee.model.OdooSyncLog;
import com.example.j2ee.repository.OdooSyncLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OdooSyncLogServiceTest {

    @Mock
    OdooSyncLogRepository repository;

    @InjectMocks
    OdooSyncLogService service;

    @Test
    void testLog_SavesWithPrimitives() {
        when(repository.save(any(OdooSyncLog.class))).thenAnswer(i -> i.getArgument(0));
        OdooSyncLog row = service.log("ABC123", 7, "direct", "http://x/order_push",
                "ABC123", 201, true, null, null, "{\"a\":1}", "{\"data\":{}}", 120, 0);
        assertEquals("ABC123", row.getPnr());
        assertEquals(7, row.getMaDonHang());
        assertEquals("airline", row.getChannelCode());
        assertTrue(row.isSuccess());
        assertEquals(0, row.getRetryCount());
        ArgumentCaptor<OdooSyncLog> cap = ArgumentCaptor.forClass(OdooSyncLog.class);
        verify(repository).save(cap.capture());
        assertEquals("direct", cap.getValue().getTarget());
    }

    @Test
    void testStatus_CountsAndLastRows() {
        OdooSyncLog last = new OdooSyncLog();
        last.setSuccess(true);
        OdooSyncLog err = new OdooSyncLog();
        err.setSuccess(false);
        when(repository.countBySuccessAndNgayTaoAfter(eq(true), any())).thenReturn(5L);
        when(repository.countBySuccessAndNgayTaoAfter(eq(false), any())).thenReturn(2L);
        when(repository.findTopByOrderByNgayTaoDesc()).thenReturn(Optional.of(last));
        when(repository.findTopBySuccessFalseOrderByNgayTaoDesc()).thenReturn(Optional.of(err));
        var out = service.status();
        assertEquals(5L, out.get("success7d"));
        assertEquals(2L, out.get("failed7d"));
        assertSame(last, out.get("lastPush"));
        assertSame(err, out.get("lastError"));
    }

    @Test
    void testLogs_DelegatesToRepository() {
        Page<OdooSyncLog> page = new PageImpl<>(List.of(new OdooSyncLog()));
        when(repository.searchLogs(eq("ABC123"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(page);
        Page<OdooSyncLog> out = service.logs("ABC123", null, null, "", Pageable.ofSize(20));
        assertEquals(1, out.getTotalElements());
    }

    @Test
    void testRetry_BlankPnrRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.retry("  "));
        assertTrue(e.getMessage().contains("PNR"));
        verify(repository, never()).save(any());
    }

    @Test
    void testRetry_NoFailedLogRejected() {
        when(repository.searchLogs(eq("ZZZ999"), isNull(), eq(false), isNull(), any(Pageable.class)))
                .thenReturn(Page.empty());
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.retry("ZZZ999"));
        assertTrue(e.getMessage().contains("ZZZ999"));
    }
}
