package com.pharmatrace.dto;

import java.time.LocalDateTime;

/**
 * DTO representing a single temperature breach window (excursion interval).
 */
public class BreachIntervalDto {

    private Long id;
    private String rfidUid;
    private String batchId;
    private String locationName;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Long startTimeEpochMs;
    private Long endTimeEpochMs;
    private long durationSeconds;
    private String durationFormatted;
    private Double peakTemperature;
    private Double minRecordedTemperature;
    private Double maxRecordedTemperature;
    private Double thresholdMin;
    private Double thresholdMax;
    private Integer readingCount;
    private boolean active;
    private String txHash;

    public BreachIntervalDto() {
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

    public Long getStartTimeEpochMs() {
        return startTimeEpochMs;
    }

    public void setStartTimeEpochMs(Long startTimeEpochMs) {
        this.startTimeEpochMs = startTimeEpochMs;
    }

    public Long getEndTimeEpochMs() {
        return endTimeEpochMs;
    }

    public void setEndTimeEpochMs(Long endTimeEpochMs) {
        this.endTimeEpochMs = endTimeEpochMs;
    }

    public long getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(long durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public String getDurationFormatted() {
        return durationFormatted;
    }

    public void setDurationFormatted(String durationFormatted) {
        this.durationFormatted = durationFormatted;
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
        return readingCount;
    }

    public void setReadingCount(Integer readingCount) {
        this.readingCount = readingCount;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getTxHash() {
        return txHash;
    }

    public void setTxHash(String txHash) {
        this.txHash = txHash;
    }
}
