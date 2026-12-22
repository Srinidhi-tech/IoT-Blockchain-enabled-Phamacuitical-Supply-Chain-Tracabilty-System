package com.pharmatrace.dto;

import com.pharmatrace.model.RfidValidityStatus;
import com.pharmatrace.model.VerificationStatus;
import java.time.LocalDateTime;

/**
 * Actuator instructions and telemetry verdict payload returned to IoT hardware (ESP32/Arduino/Raspberry Pi)
 * and web dashboard clients.
 */
public class HardwareResponse {

    private boolean success;
    private boolean valid;
    private RfidValidityStatus rfidValidity;
    private boolean buzzer;
    private String led; // "GREEN" or "RED"
    private VerificationStatus verificationStatus;
    private String txHash;
    private String ledgerStatus; // "ON_CHAIN" or "EVM_STANDBY_OFFLINE"
    private String rfidUid;
    private String batchId;
    private String locationName;
    private Double temperature;
    private Double humidity;
    private Double thresholdMin;
    private Double thresholdMax;
    private boolean temperatureBreached;
    private long breachCount;
    private long totalBreachSeconds;
    private String totalBreachFormatted;
    private boolean activeBreach;
    private String message;
    private LocalDateTime timestamp;
    private Long timestampEpochMs;

    public HardwareResponse() {
    }

    public HardwareResponse(boolean success, boolean buzzer, String led,
                            VerificationStatus verificationStatus, String txHash,
                            String batchId, String locationName, String message,
                            LocalDateTime timestamp) {
        this.success = success;
        this.buzzer = buzzer;
        this.led = led;
        this.verificationStatus = verificationStatus;
        this.txHash = txHash;
        this.batchId = batchId;
        this.locationName = locationName;
        this.message = message;
        this.timestamp = timestamp;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public RfidValidityStatus getRfidValidity() {
        return rfidValidity;
    }

    public void setRfidValidity(RfidValidityStatus rfidValidity) {
        this.rfidValidity = rfidValidity;
    }

    public boolean isBuzzer() {
        return buzzer;
    }

    public void setBuzzer(boolean buzzer) {
        this.buzzer = buzzer;
    }

    public String getLed() {
        return led;
    }

    public void setLed(String led) {
        this.led = led;
    }

    public VerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(VerificationStatus verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public String getTxHash() {
        return txHash;
    }

    public void setTxHash(String txHash) {
        this.txHash = txHash;
    }

    public String getLedgerStatus() {
        return ledgerStatus;
    }

    public void setLedgerStatus(String ledgerStatus) {
        this.ledgerStatus = ledgerStatus;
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

    public Double getTemperature() {
        return temperature;
    }

    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public Double getHumidity() {
        return humidity;
    }

    public void setHumidity(Double humidity) {
        this.humidity = humidity;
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

    public boolean isTemperatureBreached() {
        return temperatureBreached;
    }

    public void setTemperatureBreached(boolean temperatureBreached) {
        this.temperatureBreached = temperatureBreached;
    }

    public long getBreachCount() {
        return breachCount;
    }

    public void setBreachCount(long breachCount) {
        this.breachCount = breachCount;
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

    public boolean isActiveBreach() {
        return activeBreach;
    }

    public void setActiveBreach(boolean activeBreach) {
        this.activeBreach = activeBreach;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }

    public Long getTimestampEpochMs() {
        return timestampEpochMs;
    }

    public void setTimestampEpochMs(Long timestampEpochMs) {
        this.timestampEpochMs = timestampEpochMs;
    }
}
