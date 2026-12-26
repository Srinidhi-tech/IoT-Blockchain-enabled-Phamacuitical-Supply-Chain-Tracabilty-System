package com.pharmatrace;

import com.pharmatrace.dto.BreachIntervalDto;
import com.pharmatrace.dto.HardwareResponse;
import com.pharmatrace.dto.RfidSummaryResponse;
import com.pharmatrace.dto.TelemetryRequest;
import com.pharmatrace.model.ProductBatch;
import com.pharmatrace.model.RfidValidityStatus;
import com.pharmatrace.model.TelemetryLog;
import com.pharmatrace.model.VerificationStatus;
import com.pharmatrace.repository.TelemetryLogRepository;
import com.pharmatrace.repository.TemperatureBreachRepository;
import com.pharmatrace.service.BatchCustodyService;
import com.pharmatrace.service.BlockchainNotarizationService;
import com.pharmatrace.service.TelemetryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class TelemetryServiceTests {

    @Autowired
    private TelemetryService telemetryService;

    @Autowired
    private BatchCustodyService custodyService;

    @Autowired
    private BlockchainNotarizationService blockchainService;

    @Autowired
    private TelemetryLogRepository telemetryRepository;

    @Autowired
    private TemperatureBreachRepository breachRepository;

    @BeforeEach
    void setUp() {
        breachRepository.deleteAll();
        telemetryRepository.deleteAll();
        custodyService.resetBatch("VAX-B4920-COVID19");
    }

    @Test
    @DisplayName("Tag 1 (2AF52B07): Valid authorized transit scan returns valid=true, buzzer=false, led=GREEN")
    void testTag1AuthorizedScan() {
        TelemetryRequest request = new TelemetryRequest(
                "2AF52B07", "VAX-B4920-COVID19", 4.5, 46.0, "Distributor Hub (College)"
        );

        HardwareResponse response = telemetryService.processTelemetry(request);

        assertTrue(response.isSuccess());
        assertTrue(response.isValid());
        assertEquals(RfidValidityStatus.VALID, response.getRfidValidity());
        assertFalse(response.isBuzzer());
        assertEquals("GREEN", response.getLed());
        assertEquals(VerificationStatus.AUTHENTIC_VERIFIED, response.getVerificationStatus());
        assertEquals("Distributor Hub (College)", response.getLocationName());
        assertFalse(response.isActiveBreach());
        assertEquals(0L, response.getBreachCount());
        assertNotNull(response.getTxHash());
        assertTrue(response.getTxHash().startsWith("0x"));
        assertEquals(66, response.getTxHash().length());
    }

    @Test
    @DisplayName("Tag 2 (659A1707): Valid authorized custodian scan returns valid=true, buzzer=false, led=GREEN")
    void testTag2AuthorizedScan() {
        TelemetryRequest request = new TelemetryRequest(
                "659A1707", "VAX-B4920-COVID19", 5.1, 47.0, "Distributor Hub (College)"
        );

        HardwareResponse response = telemetryService.processTelemetry(request);

        assertTrue(response.isSuccess());
        assertTrue(response.isValid());
        assertEquals(RfidValidityStatus.VALID, response.getRfidValidity());
        assertFalse(response.isBuzzer());
        assertEquals("GREEN", response.getLed());
        assertEquals(VerificationStatus.AUTHENTIC_VERIFIED, response.getVerificationStatus());
    }

    @Test
    @DisplayName("Tamper test UID (TAMPER99): Classified as TAMPER, buzzer=true, led=RED, batch marked tampered")
    void testTamperUidTriggersTamperBreach() {
        TelemetryRequest request = new TelemetryRequest(
                "TAMPER99", "VAX-B4920-COVID19", 4.5, 45.0, "Distributor Hub (College)"
        );

        HardwareResponse response = telemetryService.processTelemetry(request);

        assertFalse(response.isSuccess());
        assertFalse(response.isValid());
        assertEquals(RfidValidityStatus.TAMPER, response.getRfidValidity());
        assertTrue(response.isBuzzer());
        assertEquals("RED", response.getLed());
        assertEquals(VerificationStatus.UNAUTHORIZED_TAG_BREACH, response.getVerificationStatus());

        ProductBatch batch = custodyService.getActiveBatch("VAX-B4920-COVID19");
        assertTrue(batch.getTampered());
    }

    @Test
    @DisplayName("Malformed UID: Classified as INVALID, buzzer=true, led=RED")
    void testMalformedUidTriggersInvalid() {
        TelemetryRequest request = new TelemetryRequest(
                "BAD!UID", "VAX-B4920-COVID19", 4.5, 45.0, "Distributor Hub (College)"
        );

        HardwareResponse response = telemetryService.processTelemetry(request);

        assertFalse(response.isSuccess());
        assertFalse(response.isValid());
        assertEquals(RfidValidityStatus.INVALID, response.getRfidValidity());
        assertTrue(response.isBuzzer());
        assertEquals("RED", response.getLed());
    }

    @Test
    @DisplayName("Authorized tag + thermal breach interval tracking (open, peak update, close, duration)")
    void testThermalBreachIntervalTracking() {
        // 1. Breach starts at t=0 (10.0°C)
        TelemetryRequest r1 = new TelemetryRequest("2AF52B07", "VAX-B4920-COVID19", 10.0, 50.0, "Distributor Hub (College)");
        r1.setTimestamp("2026-12-22T10:00:00");
        HardwareResponse res1 = telemetryService.processTelemetry(r1);
        assertTrue(res1.isValid());
        assertFalse(res1.isSuccess());
        assertTrue(res1.isBuzzer());
        assertEquals("RED", res1.getLed());
        assertEquals(VerificationStatus.THERMAL_BREACH, res1.getVerificationStatus());
        assertTrue(res1.isActiveBreach());
        assertEquals(1L, res1.getBreachCount());

        // 2. Peak excursion at t=4s (12.5°C)
        TelemetryRequest r2 = new TelemetryRequest("2AF52B07", "VAX-B4920-COVID19", 12.5, 51.0, "Distributor Hub (College)");
        r2.setTimestamp("2026-12-22T10:00:04");
        HardwareResponse res2 = telemetryService.processTelemetry(r2);
        assertTrue(res2.isActiveBreach());
        assertEquals(1L, res2.getBreachCount());
        assertEquals(4L, res2.getTotalBreachSeconds());

        // 3. Returns to safe range at t=10s (5.0°C) -> closes window
        TelemetryRequest r3 = new TelemetryRequest("2AF52B07", "VAX-B4920-COVID19", 5.0, 46.0, "Distributor Hub (College)");
        r3.setTimestamp("2026-12-22T10:00:10");
        HardwareResponse res3 = telemetryService.processTelemetry(r3);
        assertTrue(res3.isSuccess());
        assertFalse(res3.isBuzzer());
        assertEquals("GREEN", res3.getLed());
        assertFalse(res3.isActiveBreach());
        assertEquals(1L, res3.getBreachCount());
        assertEquals(10L, res3.getTotalBreachSeconds());

        // Verify summary DTO
        RfidSummaryResponse summary = telemetryService.getRfidSummary("2AF52B07");
        assertEquals(RfidValidityStatus.VALID, summary.getValidityStatus());
        assertEquals(1L, summary.getBreachCount());
        assertEquals(10L, summary.getTotalBreachSeconds());
        assertEquals("10s", summary.getTotalBreachFormatted());
        assertFalse(summary.isActiveBreach());

        List<BreachIntervalDto> intervals = summary.getBreachIntervals();
        assertEquals(1, intervals.size());
        assertEquals(12.5, intervals.get(0).getPeakTemperature());
        assertEquals(10L, intervals.get(0).getDurationSeconds());
        assertEquals(2, intervals.get(0).getReadingCount());
        assertFalse(intervals.get(0).isActive());

        // Ensure H2 telemetry persistence
        List<TelemetryLog> logs = telemetryRepository.findAll();
        assertEquals(3, logs.size());
    }

    @Test
    @DisplayName("Multi-hub custody state progression across the 3 hubs")
    void testMultiHubCustodyProgression() {
        telemetryService.processTelemetry(new TelemetryRequest("2AF52B07", "VAX-B4920-COVID19", 4.0, 45.0, "Manufacturer Hub"));
        ProductBatch b1 = custodyService.getActiveBatch("VAX-B4920-COVID19");
        assertEquals(1, b1.getCustodyStep());
        assertEquals("Manufacturer Hub", b1.getCurrentHub());

        telemetryService.processTelemetry(new TelemetryRequest("659A1707", "VAX-B4920-COVID19", 4.8, 46.0, "Distributor Hub (College)"));
        ProductBatch b2 = custodyService.getActiveBatch("VAX-B4920-COVID19");
        assertEquals(2, b2.getCustodyStep());
        assertEquals("Distributor Hub (College)", b2.getCurrentHub());

        telemetryService.processTelemetry(new TelemetryRequest("2AF52B07", "VAX-B4920-COVID19", 3.9, 44.0, "Consumer Hospital"));
        ProductBatch b3 = custodyService.getActiveBatch("VAX-B4920-COVID19");
        assertEquals(3, b3.getCustodyStep());
        assertEquals("Consumer Hospital", b3.getCurrentHub());
    }

    @Test
    @DisplayName("Blockchain Notarization: Keccak-256 deterministic cryptographic hash calculation")
    void testKeccak256HashNotarization() {
        String hash1 = blockchainService.generateTelemetryTxHash(
                "VAX-B4920-COVID19", "2AF52B07", 4.5, 45.0, "Manufacturer Hub", "AUTHENTIC_VERIFIED", null
        );
        String hash2 = blockchainService.generateTelemetryTxHash(
                "VAX-B4920-COVID19", "2AF52B07", 4.5, 45.0, "Manufacturer Hub", "AUTHENTIC_VERIFIED", null
        );

        assertNotNull(hash1);
        assertTrue(hash1.startsWith("0x"));
        assertEquals(hash1, hash2);
    }
}
