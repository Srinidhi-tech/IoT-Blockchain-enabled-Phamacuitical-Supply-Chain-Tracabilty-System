package com.pharmatrace.controller;

import com.pharmatrace.config.PharmaTraceProperties;
import com.pharmatrace.dto.HardwareResponse;
import com.pharmatrace.dto.RfidSummaryResponse;
import com.pharmatrace.dto.TelemetryRequest;
import com.pharmatrace.model.TelemetryLog;
import com.pharmatrace.service.BlockchainNotarizationService;
import com.pharmatrace.service.TelemetryService;
import com.pharmatrace.util.DurationFormatter;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * REST controller for IoT hardware telemetry ingestion and rolling live-temperature queries.
 */
@RestController
@RequestMapping("/api/telemetry")
public class TelemetryRestController {

    private final TelemetryService telemetryService;
    private final BlockchainNotarizationService blockchainService;
    private final PharmaTraceProperties properties;

    public TelemetryRestController(TelemetryService telemetryService,
                                   BlockchainNotarizationService blockchainService,
                                   PharmaTraceProperties properties) {
        this.telemetryService = telemetryService;
        this.blockchainService = blockchainService;
        this.properties = properties;
    }

    /**
     * Ingestion endpoint for hardware telemetry (RFID MFRC522 + DHT22 on ESP32/Arduino).
     */
    @PostMapping
    public ResponseEntity<HardwareResponse> ingestTelemetry(@Valid @RequestBody TelemetryRequest request) {
        HardwareResponse response = telemetryService.processTelemetry(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Returns the latest telemetry reading enriched with server time and breach summary state.
     */
    @GetMapping("/latest")
    public ResponseEntity<?> getLatestTelemetry(
            @RequestParam(required = false) String rfidUid,
            @RequestParam(required = false) String batchId) {
        Optional<TelemetryLog> latestOpt = telemetryService.getLatestTelemetry(rfidUid, batchId);
        if (latestOpt.isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        TelemetryLog latest = latestOpt.get();
        RfidSummaryResponse rfidSummary = telemetryService.getRfidSummary(latest.getRfidUid());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", latest.getId());
        payload.put("rfidUid", latest.getRfidUid());
        payload.put("batchId", latest.getBatchId());
        payload.put("temperature", latest.getTemperature());
        payload.put("humidity", latest.getHumidity());
        payload.put("locationName", latest.getLocationName());
        payload.put("latitude", latest.getLatitude());
        payload.put("longitude", latest.getLongitude());
        payload.put("verificationStatus", latest.getVerificationStatus());
        payload.put("rfidValidity", latest.getRfidValidity());
        payload.put("valid", latest.isValid());
        payload.put("temperatureBreached", latest.getTemperatureBreached());
        payload.put("thresholdMin", latest.getThresholdMin() != null ? latest.getThresholdMin() : properties.getTemperature().getMin());
        payload.put("thresholdMax", latest.getThresholdMax() != null ? latest.getThresholdMax() : properties.getTemperature().getMax());
        payload.put("txHash", latest.getTxHash());
        payload.put("ledgerStatus", latest.getLedgerStatus());
        payload.put("timestamp", latest.getTimestamp());
        payload.put("timestampEpochMs", latest.getTimestampEpochMs());
        payload.put("serverTimeEpochMs", System.currentTimeMillis());
        payload.put("buzzerActive", latest.getBuzzerActive());
        payload.put("ledColor", latest.getLedColor());
        payload.put("notes", latest.getNotes());
        payload.put("breachCount", rfidSummary.getBreachCount());
        payload.put("totalBreachSeconds", rfidSummary.getTotalBreachSeconds());
        payload.put("totalBreachFormatted", rfidSummary.getTotalBreachFormatted());
        payload.put("activeBreach", rfidSummary.isActiveBreach());
        return ResponseEntity.ok(payload);
    }

    /**
     * Returns rolling telemetry history (newest first), clamped between 1 and 500 records.
     */
    @GetMapping("/history")
    public ResponseEntity<List<TelemetryLog>> getTelemetryHistory(
            @RequestParam(defaultValue = "60") int limit,
            @RequestParam(required = false) String rfidUid,
            @RequestParam(required = false) String batchId) {
        return ResponseEntity.ok(telemetryService.getRecentTelemetryLogs(limit, rfidUid, batchId));
    }

    /**
     * Returns operational telemetry statistics, breach rollups, and blockchain ledger status.
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        long totalBreachSeconds = telemetryService.getTotalTemperatureBreachSeconds();
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalLogs", telemetryService.getTotalLogsCount());
        stats.put("totalBreaches", telemetryService.getBreachCount());
        stats.put("temperatureBreachIntervals", telemetryService.getTemperatureBreachIntervalCount());
        stats.put("activeTemperatureBreaches", telemetryService.getActiveTemperatureBreachCount());
        stats.put("totalBreachSeconds", totalBreachSeconds);
        stats.put("totalBreachFormatted", DurationFormatter.formatSeconds(totalBreachSeconds));
        stats.put("tempMin", properties.getTemperature().getMin());
        stats.put("tempMax", properties.getTemperature().getMax());
        stats.put("evmConnected", blockchainService.isEvmConnected());
        stats.put("ledgerStatus", blockchainService.getLedgerStatus());
        stats.put("evmVersion", blockchainService.getEvmClientVersion());
        stats.put("evmStandbyReason", blockchainService.getStandbyReason());
        stats.put("serverTimeEpochMs", System.currentTimeMillis());
        return ResponseEntity.ok(stats);
    }
}
