package com.pharmatrace.controller;

import com.pharmatrace.dto.RfidSummaryResponse;
import com.pharmatrace.service.TelemetryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for RFID validity lookup, blockchain ledger status,
 * and temperature breach history per tag.
 */
@RestController
@RequestMapping("/api/rfid")
public class RfidRestController {

    private final TelemetryService telemetryService;

    public RfidRestController(TelemetryService telemetryService) {
        this.telemetryService = telemetryService;
    }

    /**
     * Returns validity status (VALID / INVALID / TAMPER), latest blockchain/ledger fields,
     * breach count, total breach duration (seconds & formatted), and individual breach intervals.
     */
    @GetMapping("/{rfidUid}/summary")
    public ResponseEntity<RfidSummaryResponse> getRfidSummary(@PathVariable String rfidUid) {
        return ResponseEntity.ok(telemetryService.getRfidSummary(rfidUid));
    }
}
