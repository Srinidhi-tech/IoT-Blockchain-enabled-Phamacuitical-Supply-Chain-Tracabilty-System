package com.pharmatrace.repository;

import com.pharmatrace.model.TemperatureBreach;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TemperatureBreachRepository extends JpaRepository<TemperatureBreach, Long> {

    Optional<TemperatureBreach> findFirstByRfidUidAndActiveTrueOrderByStartTimeDesc(String rfidUid);

    List<TemperatureBreach> findByRfidUidOrderByStartTimeDesc(String rfidUid);

    List<TemperatureBreach> findByBatchIdOrderByStartTimeDesc(String batchId);

    List<TemperatureBreach> findAllByOrderByStartTimeDesc();

    long countByRfidUid(String rfidUid);

    long countByActiveTrue();
}
