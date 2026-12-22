package com.pharmatrace.dto;

import com.pharmatrace.model.RfidValidityStatus;
import com.pharmatrace.model.TelemetryLog;
import com.pharmatrace.model.VerificationStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Complete lookup summary for GET /api/rfid/{rfidUid}/summary.
 */
public class RfidSummaryResponse {

    private String rfidUid;
    private String label;
    private RfidValidityStatus validityStatus;
    private boolean valid;
    private String batchId;
    private String productName;
    private String currentHub;
    private Integer custodyStep;
    private boolean tampered;
    private long scanCount;
    private LocalDateTime lastSeen;
    private Long lastSeenEpochMs;
    private Double lastTemperature;
    private Double lastHumidity;
    private String lastLocationName;
    private VerificationStatus lastVerificationStatus;
    private String latestTxHash;
    private String ledgerStatus;
    private boolean evmConnected;
    private String evmVersion;
    private Double thresholdMin;
    private Double thresholdMax;
    private long breachCount;
    private boolean activeBreach;
    private long totalBreachSeconds;
    private String totalBreachFormatted;
    private List<BreachIntervalDto> breachIntervals;
    private List<TelemetryLog> recentLedgerEntries;

    public RfidSummaryResponse() {
    }

    public String getRfidUid() {
        return rfidUid;
    }

    public void setRfidUid(String rfidUid) {
        this.rfidUid = rfidUid;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public RfidValidityStatus getValidityStatus() {
        return validityStatus;
    }

    public void setValidityStatus(RfidValidityStatus validityStatus) {
        this.validityStatus = validityStatus;
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public String getCurrentHub() {
        return currentHub;
    }

    public void setCurrentHub(String currentHub) {
        this.currentHub = currentHub;
    }

    public Integer getCustodyStep() {
        return custodyStep;
    }

    public void setCustodyStep(Integer custodyStep) {
        this.custodyStep = custodyStep;
    }

    public boolean isTampered() {
        return tampered;
    }

    public void setTampered(boolean tampered) {
        this.tampered = tampered;
    }

    public long getScanCount() {
        return scanCount;
    }

    public void setScanCount(long scanCount) {
        this.scanCount = scanCount;
    }

    public LocalDateTime getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(LocalDateTime lastSeen) {
        this.lastSeen = lastSeen;
    }

    public Long getLastSeenEpochMs() {
        return lastSeenEpochMs;
    }

    public void setLastSeenEpochMs(Long lastSeenEpochMs) {
        this.lastSeenEpochMs = lastSeenEpochMs;
    }

    public Double getLastTemperature() {
        return lastTemperature;
    }

    public void setLastTemperature(Double lastTemperature) {
        this.lastTemperature = lastTemperature;
    }

    public Double getLastHumidity() {
        return lastHumidity;
    }

    public void setLastHumidity(Double lastHumidity) {
        this.lastHumidity = lastHumidity;
    }

    public String getLastLocationName() {
        return lastLocationName;
    }

    public void setLastLocationName(String lastLocationName) {
        this.lastLocationName = lastLocationName;
    }

    public VerificationStatus getLastVerificationStatus() {
        return lastVerificationStatus;
    }

    public void setLastVerificationStatus(VerificationStatus lastVerificationStatus) {
        this.lastVerificationStatus = lastVerificationStatus;
    }

    public String getLatestTxHash() {
        return latestTxHash;
    }

    public void setLatestTxHash(String latestTxHash) {
        this.latestTxHash = latestTxHash;
    }

    public String getLedgerStatus() {
        return ledgerStatus;
    }

    public void setLedgerStatus(String ledgerStatus) {
        this.ledgerStatus = ledgerStatus;
    }

    public boolean isEvmConnected() {
        return evmConnected;
    }

    public void setEvmConnected(boolean evmConnected) {
        this.evmConnected = evmConnected;
    }

    public String getEvmVersion() {
        return evmVersion;
    }

    public void setEvmVersion(String evmVersion) {
        this.evmVersion = evmVersion;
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

    public long getBreachCount() {
        return breachCount;
    }

    public void setBreachCount(long breachCount) {
        this.breachCount = breachCount;
    }

    public boolean isActiveBreach() {
        return activeBreach;
    }

    public void setActiveBreach(boolean activeBreach) {
        this.activeBreach = activeBreach;
    }

    public long getTotalBreachSeconds() {
        return totalBreachSeconds;
    }

    public void setTotalBreachSeconds(long totalBreachSeconds) {
        this.totalBreachSeconds = totalBreachSeconds;
    }

    public String getTotalBreachFormatted() {
        return totalBreachFormatted;
    }

    public void setTotalBreachFormatted(String totalBreachFormatted) {
        this.totalBreachFormatted = totalBreachFormatted;
    }

    public List<BreachIntervalDto> getBreachIntervals() {
        return breachIntervals;
    }

    public void setBreachIntervals(List<BreachIntervalDto> breachIntervals) {
        this.breachIntervals = breachIntervals;
    }

    public List<TelemetryLog> getRecentLedgerEntries() {
        return recentLedgerEntries;
    }

    public void setRecentLedgerEntries(List<TelemetryLog> recentLedgerEntries) {
        this.recentLedgerEntries = recentLedgerEntries;
    }
}
