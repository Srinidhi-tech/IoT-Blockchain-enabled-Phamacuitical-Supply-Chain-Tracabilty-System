package com.pharmatrace.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * Persisted temperature excursion interval (window during which a tag/batch stayed
 * continuously outside the configured cold-chain min/max threshold).
 */
@Entity
@Table(name = "temperature_breaches", indexes = {
    @Index(name = "idx_breach_rfid", columnList = "rfidUid"),
    @Index(name = "idx_breach_batch", columnList = "batchId"),
    @Index(name = "idx_breach_active", columnList = "active"),
    @Index(name = "idx_breach_start", columnList = "startTime")
})
public class TemperatureBreach {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String rfidUid;

    @Column(nullable = false, length = 100)
    private String batchId;

    @Column(nullable = false, length = 120)
    private String locationName;

    @Column(nullable = false)
    private LocalDateTime startTime;

    @Column
    private LocalDateTime endTime;

    @Column(nullable = false)
    private LocalDateTime lastSeenTime;

    @Column(nullable = false)
    private Long durationSeconds = 0L;

    @Column(nullable = false)
    private Double peakTemperature;

    @Column(nullable = false)
    private Double minRecordedTemperature;

    @Column(nullable = false)
    private Double maxRecordedTemperature;

    @Column(nullable = false)
    private Double thresholdMin;

    @Column(nullable = false)
    private Double thresholdMax;

    @Column(nullable = false)
    private Integer readingCount = 1;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(length = 100)
    private String txHash;

    public TemperatureBreach() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRfidUid() {
        return rfidUid;
    }

    public void setRfidUid(String rfidUid) {
        this.rfidUid = rfidUid;
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getLocationName() {
        return locationName;
    }

    public void setLocationName(String locationName) {
        this.locationName = locationName;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalDateTime startTime) {
        this.startTime = startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    public LocalDateTime getLastSeenTime() {
        return lastSeenTime;
    }

    public void setLastSeenTime(LocalDateTime lastSeenTime) {
        this.lastSeenTime = lastSeenTime;
    }

    public Long getDurationSeconds() {
        return durationSeconds != null ? durationSeconds : 0L;
    }

    public void setDurationSeconds(Long durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public Double getPeakTemperature() {
        return peakTemperature;
    }

    public void setPeakTemperature(Double peakTemperature) {
        this.peakTemperature = peakTemperature;
    }

    public Double getMinRecordedTemperature() {
        return minRecordedTemperature;
    }

    public void setMinRecordedTemperature(Double minRecordedTemperature) {
        this.minRecordedTemperature = minRecordedTemperature;
    }

    public Double getMaxRecordedTemperature() {
        return maxRecordedTemperature;
    }

    public void setMaxRecordedTemperature(Double maxRecordedTemperature) {
        this.maxRecordedTemperature = maxRecordedTemperature;
    }

    public Double getThresholdMin() {
        return thresholdMin;
    }

    public void setThresholdMin(Double thresholdMin) {
        this.thresholdMin = thresholdMin;
    }

    public Double getThresholdMax() {
        return thresholdMax;
    }

    public void setThresholdMax(Double thresholdMax) {
        this.thresholdMax = thresholdMax;
    }

    public Integer getReadingCount() {
        return readingCount != null ? readingCount : 0;
    }

    public void setReadingCount(Integer readingCount) {
        this.readingCount = readingCount;
    }

    public Boolean getActive() {
        return active != null && active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public String getTxHash() {
        return txHash;
    }

    public void setTxHash(String txHash) {
        this.txHash = txHash;
    }
}
