package com.pharmatrace.controller;

import com.pharmatrace.config.PharmaTraceProperties;
import com.pharmatrace.service.BlockchainNotarizationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Hosted runtime configuration and health check endpoints.
 * Keeps frontend clients free of hardcoded IPs, ports, or thresholds.
 */
@RestController
@RequestMapping("/api")
public class SystemConfigController {

    private final PharmaTraceProperties properties;
    private final BlockchainNotarizationService blockchainService;

    public SystemConfigController(PharmaTraceProperties properties,
                                  BlockchainNotarizationService blockchainService) {
        this.properties = properties;
        this.blockchainService = blockchainService;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("timestamp", Instant.now().toString());
        body.put("ledgerStatus", blockchainService.getLedgerStatus());
        body.put("evmConnected", blockchainService.isEvmConnected());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> config() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("apiBaseUrl", properties.getApiBaseUrl());
        body.put("pollIntervalMs", properties.getPollIntervalMs());
        body.put("staleAfterSeconds", properties.getStaleAfterSeconds());
        body.put("tempMin", properties.getTemperature().getMin());
        body.put("tempMax", properties.getTemperature().getMax());
        body.put("humidityMin", properties.getHumidity().getMin());
        body.put("humidityMax", properties.getHumidity().getMax());
        body.put("defaultBatchId", properties.getDefaultBatchId());
        body.put("authorizedUids", properties.getRfid().getAuthorizedUids());
        body.put("ledgerStatus", blockchainService.getLedgerStatus());
        body.put("evmConnected", blockchainService.isEvmConnected());
        body.put("evmVersion", blockchainService.getEvmClientVersion());
        return ResponseEntity.ok(body);
    }
}
