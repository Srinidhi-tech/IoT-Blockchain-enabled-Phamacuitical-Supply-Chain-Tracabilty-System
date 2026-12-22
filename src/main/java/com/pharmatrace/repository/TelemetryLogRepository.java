package com.pharmatrace.repository;

import com.pharmatrace.model.TelemetryLog;
import com.pharmatrace.model.VerificationStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TelemetryLogRepository extends JpaRepository<TelemetryLog, Long> {

    List<TelemetryLog> findAllByOrderByTimestampDesc();

    List<TelemetryLog> findAllByOrderByTimestampDesc(Pageable pageable);

    List<TelemetryLog> findTop25ByOrderByTimestampDesc();

    Optional<TelemetryLog> findTop1ByOrderByTimestampDesc();

    Optional<TelemetryLog> findTop1ByRfidUidIgnoreCaseOrderByTimestampDesc(String rfidUid);

    Optional<TelemetryLog> findTop1ByBatchIdOrderByTimestampDesc(String batchId);

    List<TelemetryLog> findByRfidUidIgnoreCaseOrderByTimestampDesc(String rfidUid);

    List<TelemetryLog> findByRfidUidIgnoreCaseOrderByTimestampDesc(String rfidUid, Pageable pageable);

    List<TelemetryLog> findByBatchIdOrderByTimestampDesc(String batchId);

    List<TelemetryLog> findByBatchIdOrderByTimestampDesc(String batchId, Pageable pageable);

    long countByRfidUidIgnoreCase(String rfidUid);

    long countByVerificationStatus(VerificationStatus status);

    long countByRfidUidIgnoreCaseAndVerificationStatus(String rfidUid, VerificationStatus status);
}
