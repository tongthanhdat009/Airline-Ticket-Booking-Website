package com.example.j2ee.repository;

import com.example.j2ee.model.OdooSyncLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OdooSyncLogRepository extends JpaRepository<OdooSyncLog, Long> {

    Optional<OdooSyncLog> findTopByOrderByNgayTaoDesc();

    Optional<OdooSyncLog> findTopBySuccessFalseOrderByNgayTaoDesc();

    long countBySuccessAndNgayTaoAfter(boolean success, LocalDateTime after);

    List<OdooSyncLog> findByExternalIdOrderByNgayTaoDesc(String externalId);

    @Query("select l from OdooSyncLog l where "
            + "(:pnr is null or l.pnr = :pnr) and "
            + "(:target is null or l.target = :target) and "
            + "(:success is null or l.success = :success) and "
            + "(cast(:search as string) is null or l.externalId like concat('%', cast(:search as string), '%') "
            + "or l.message like concat('%', cast(:search as string), '%'))")
    Page<OdooSyncLog> searchLogs(@Param("pnr") String pnr,
                                 @Param("target") String target,
                                 @Param("success") Boolean success,
                                 @Param("search") String search,
                                 Pageable pageable);
}
