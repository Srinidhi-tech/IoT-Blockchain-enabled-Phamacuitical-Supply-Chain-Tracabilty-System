package com.pharmatrace.service;

import com.pharmatrace.config.PharmaTraceProperties;
import com.pharmatrace.dto.BreachIntervalDto;
import com.pharmatrace.dto.HardwareResponse;
import com.pharmatrace.dto.RfidSummaryResponse;
import com.pharmatrace.dto.TelemetryRequest;
import com.pharmatrace.model.ProductBatch;
import com.pharmatrace.model.RfidValidityStatus;
import com.pharmatrace.model.TelemetryLog;
import com.pharmatrace.model.TemperatureBreach;
import com.pharmatrace.model.VerificationStatus;
import com.pharmatrace.repository.ProductBatchRepository;
import com.pharmatrace.repository.TelemetryLogRepository;
import com.pharmatrace.repository.TemperatureBreachRepository;
import com.pharmatrace.util.DurationFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class TelemetryService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    private static final int DEFAULT_HISTORY_LIMIT = 60;
    private static final int MAX_HISTORY_LIMIT = 500;

    private final TelemetryLogRepository telemetryRepository;
    private final TemperatureBreachRepository breachRepository;
    private final ProductBatchRepository batchRepository;
    private final BatchCustodyService custodyService;
    private final BlockchainNotarizationService blockchainService;
    private final PharmaTraceProperties properties;

    public TelemetryService(TelemetryLogRepository telemetryRepository,
                            TemperatureBreachRepository breachRepository,
                            ProductBatchRepository batchRepository,
                            BatchCustodyService custodyService,
                            BlockchainNotarizationService blockchainService,
                            PharmaTraceProperties properties) {
        this.telemetryRepository = telemetryRepository;
        this.breachRepository = breachRepository;
        this.batchRepository = batchRepository;
        this.custodyService = custodyService;
        this.blockchainService = blockchainService;
        this.properties = properties;
    }

    /**
     * Ingests IoT hardware telemetry, validates RFID authorization (VALID / INVALID / TAMPER),
     * evaluates configured min/max temperature thresholds, updates breach interval count & duration,
     * seals a Keccak-256 hash, and persists to H2.
     */
    @Transactional
    public HardwareResponse processTelemetry(TelemetryRequest request) {
        LocalDateTime eventTime = parseTimestamp(request.getTimestamp());
        String batchId = (request.getBatchId() != null && !request.getBatchId().trim().isEmpty())
                ? request.getBatchId().trim()
                : properties.getDefaultBatchId();

        ProductBatch batch = custodyService.getActiveBatch(batchId);
        String rawRfid = request.getRfidUid() != null ? request.getRfidUid().trim() : "";
        String normalizedRfid = custodyService.normalizeRfid(rawRfid);
        String rfidForStorage = normalizedRfid.isEmpty() ? rawRfid.toUpperCase() : normalizedRfid;

        Double temperature = request.getTemperature() != null ? request.getTemperature() : 0.0;
        Double humidity = request.getHumidity() != null ? request.getHumidity() : 0.0;

        Double minTemp = properties.getTemperature().getMin();
        Double maxTemp = properties.getTemperature().getMax();
        boolean tempBreached = (temperature < minTemp || temperature > maxTemp);

        RfidValidityStatus validity = custodyService.classifyRfid(rfidForStorage, true);
        boolean authorized = (validity == RfidValidityStatus.VALID);

        VerificationStatus status;
        boolean buzzerActive;
        String ledColor;
        String responseMessage;
        String resolvedLocation;

        if (!authorized) {
            status = VerificationStatus.UNAUTHORIZED_TAG_BREACH;
            buzzerActive = true;
            ledColor = "RED";
            resolvedLocation = (request.getLocationName() != null && !request.getLocationName().trim().isEmpty())
                    ? request.getLocationName().trim()
                    : batch.getCurrentHub();
            batch.setTampered(true);
            String verdictWord = validity == RfidValidityStatus.TAMPER ? "TAMPER BREACH" : "INVALID RFID TAG";
            responseMessage = String.format(
                    "%s: Unauthorized RFID Tag UID [%s] rejected! Buzzer [ACTIVE], LED [RED].%s",
                    verdictWord,
                    rfidForStorage,
                    tempBreached ? String.format(" Temperature %.1f°C also outside %.1f°C–%.1f°C.", temperature, minTemp, maxTemp) : ""
            );
            log.warn("{} detected: tag={} batch={} temp={}C", verdictWord, rfidForStorage, batchId, temperature);
        } else {
            resolvedLocation = custodyService.advanceOrResolveHub(batch, request.getLocationName());
            String tagLabel = custodyService.getTagLabel(rfidForStorage);

            if (tempBreached) {
                status = VerificationStatus.THERMAL_BREACH;
                buzzerActive = true;
                ledColor = "RED";
                responseMessage = String.format(
                        "THERMAL BREACH: Temperature %.1f°C outside safe threshold (%.1f°C – %.1f°C) for %s at %s. Buzzer [ACTIVE], LED [RED].",
                        temperature, minTemp, maxTemp, tagLabel, resolvedLocation
                );
                log.warn("THERMAL BREACH: tag={} batch={} temp={}C range=[{}, {}]", rfidForStorage, batchId, temperature, minTemp, maxTemp);
            } else {
                status = VerificationStatus.AUTHENTIC_VERIFIED;
                buzzerActive = false;
                ledColor = "GREEN";
                batch.setTampered(false);
                responseMessage = String.format(
                        "VALID RFID VERIFIED: %s custody validated at %s. Cold-chain safe at %.1f°C.",
                        tagLabel, resolvedLocation, temperature
                );
                log.info("VALID SCAN: batch={} tag={} hub={} temp={}C", batchId, rfidForStorage, resolvedLocation, temperature);
            }
        }

        // Determine coordinates
        Double latitude = request.getLatitude();
        Double longitude = request.getLongitude();
        if (latitude == null || longitude == null) {
            double[] coords = custodyService.getHubCoordinates(resolvedLocation);
            latitude = coords[0];
            longitude = coords[1];
        }

        // Compute Keccak-256 cryptographic hash (EVM Standby / On-Chain Notarization)
        String txHash = blockchainService.generateTelemetryTxHash(
                batchId, rfidForStorage, temperature, humidity, resolvedLocation, status.name(), eventTime
        );
        String ledgerStatus = blockchainService.getLedgerStatus();

        // Update persisted temperature breach intervals for this RFID UID
        boolean activeBreach = updateBreachState(
                rfidForStorage, batchId, resolvedLocation, temperature, minTemp, maxTemp, tempBreached, eventTime, txHash
        );

        // Persist TelemetryLog to H2 database
        TelemetryLog logEntity = new TelemetryLog(
                rfidForStorage,
                batchId,
                temperature,
                humidity,
                resolvedLocation,
                latitude,
                longitude,
                status,
                txHash,
                eventTime
        );
        logEntity.setRfidValidity(validity);
        logEntity.setTemperatureBreached(tempBreached);
        logEntity.setThresholdMin(minTemp);
        logEntity.setThresholdMax(maxTemp);
        logEntity.setLedgerStatus(ledgerStatus);
        logEntity.setBuzzerActive(buzzerActive);
        logEntity.setLedColor(ledColor);
        logEntity.setNotes(responseMessage);
        telemetryRepository.save(logEntity);

        // Update ProductBatch state
        batch.setLastStatus(status);
        batch.setLastTemperature(temperature);
        batch.setLastHumidity(humidity);
        batch.setLastTxHash(txHash);
        batch.setLastUpdated(eventTime);
        batchRepository.save(batch);

        // Summarize cumulative breach count & duration for this RFID
        List<TemperatureBreach> rfidBreaches = breachRepository.findByRfidUidOrderByStartTimeDesc(rfidForStorage);
        long breachCount = rfidBreaches.size();
        long totalBreachSeconds = rfidBreaches.stream()
                .mapToLong(TemperatureBreach::getDurationSeconds)
                .sum();

        HardwareResponse response = new HardwareResponse(
                status == VerificationStatus.AUTHENTIC_VERIFIED,
                buzzerActive,
                ledColor,
                status,
                txHash,
                batchId,
                resolvedLocation,
                responseMessage,
                eventTime
        );
        response.setValid(authorized);
        response.setRfidValidity(validity);
        response.setLedgerStatus(ledgerStatus);
        response.setRfidUid(rfidForStorage);
        response.setTemperature(temperature);
        response.setHumidity(humidity);
        response.setThresholdMin(minTemp);
        response.setThresholdMax(maxTemp);
        response.setTemperatureBreached(tempBreached);
        response.setBreachCount(breachCount);
        response.setTotalBreachSeconds(totalBreachSeconds);
        response.setTotalBreachFormatted(DurationFormatter.formatSeconds(totalBreachSeconds));
        response.setActiveBreach(activeBreach);
        response.setTimestampEpochMs(toEpochMs(eventTime));
        return response;
    }

    /**
     * Maintains continuous temperature excursion intervals per RFID UID.
     * - Opens a new interval when temperature exits [minTemp, maxTemp].
     * - Extends duration and updates peak excursion while still outside threshold.
     * - Closes the interval once temperature returns within threshold.
     */
    private boolean updateBreachState(String rfidUid, String batchId, String locationName,
                                      double temperature, double minTemp, double maxTemp,
                                      boolean outOfThreshold, LocalDateTime eventTime, String txHash) {
        Optional<TemperatureBreach> openOpt =
                breachRepository.findFirstByRfidUidAndActiveTrueOrderByStartTimeDesc(rfidUid);

        if (outOfThreshold) {
            if (openOpt.isEmpty()) {
                TemperatureBreach breach = new TemperatureBreach();
                breach.setRfidUid(rfidUid);
                breach.setBatchId(batchId);
                breach.setLocationName(locationName);
                breach.setStartTime(eventTime);
                breach.setLastSeenTime(eventTime);
                breach.setEndTime(null);
                breach.setDurationSeconds(0L);
                breach.setPeakTemperature(temperature);
                breach.setMinRecordedTemperature(temperature);
                breach.setMaxRecordedTemperature(temperature);
                breach.setThresholdMin(minTemp);
                breach.setThresholdMax(maxTemp);
                breach.setReadingCount(1);
                breach.setActive(true);
                breach.setTxHash(txHash);
                breachRepository.save(breach);
            } else {
                TemperatureBreach breach = openOpt.get();
                LocalDateTime effectiveLast = eventTime.isAfter(breach.getLastSeenTime())
                        ? eventTime
                        : breach.getLastSeenTime();
                breach.setLastSeenTime(effectiveLast);
                breach.setDurationSeconds(Math.max(0L, Duration.between(breach.getStartTime(), effectiveLast).getSeconds()));
                breach.setMinRecordedTemperature(Math.min(breach.getMinRecordedTemperature(), temperature));
                breach.setMaxRecordedTemperature(Math.max(breach.getMaxRecordedTemperature(), temperature));
                if (deviationFromBand(temperature, minTemp, maxTemp)
                        >= deviationFromBand(breach.getPeakTemperature(), breach.getThresholdMin(), breach.getThresholdMax())) {
                    breach.setPeakTemperature(temperature);
                }
                breach.setReadingCount(breach.getReadingCount() + 1);
                breach.setLocationName(locationName);
                breach.setTxHash(txHash);
                breachRepository.save(breach);
            }
            return true;
        } else {
            if (openOpt.isPresent()) {
                TemperatureBreach breach = openOpt.get();
                LocalDateTime effectiveEnd = eventTime.isAfter(breach.getLastSeenTime())
                        ? eventTime
                        : breach.getLastSeenTime();
                breach.setLastSeenTime(effectiveEnd);
                breach.setEndTime(effectiveEnd);
                breach.setDurationSeconds(Math.max(0L, Duration.between(breach.getStartTime(), effectiveEnd).getSeconds()));
                breach.setActive(false);
                breachRepository.save(breach);
            }
            return false;
        }
    }

    private double deviationFromBand(double temp, double minTemp, double maxTemp) {
        if (temp > maxTemp) {
            return temp - maxTemp;
        }
        if (temp < minTemp) {
            return minTemp - temp;
        }
        return 0.0;
    }

    /**
     * Parses optional incoming timestamp strings cleanly without failing on UTC "Z" offsets
     * or epoch milliseconds.
     */
    private LocalDateTime parseTimestamp(String rawTimestamp) {
        if (rawTimestamp == null || rawTimestamp.trim().isEmpty()) {
            return LocalDateTime.now();
        }
        String trimmed = rawTimestamp.trim();
        try {
            if (trimmed.matches("^\\d{10,13}$")) {
                long numeric = Long.parseLong(trimmed);
                Instant instant = trimmed.length() <= 10
                        ? Instant.ofEpochSecond(numeric)
                        : Instant.ofEpochMilli(numeric);
                return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
            }
            try {
                OffsetDateTime odt = OffsetDateTime.parse(trimmed);
                return LocalDateTime.ofInstant(odt.toInstant(), ZoneId.systemDefault());
            } catch (DateTimeParseException ignored) {
                return LocalDateTime.parse(trimmed);
            }
        } catch (Exception ex) {
            log.warn("Unparseable incoming timestamp '{}', falling back to server time: {}", trimmed, ex.getMessage());
            return LocalDateTime.now();
        }
    }

    /**
     * Builds the full validity, ledger, and temperature breach history summary for an RFID UID.
     */
    public RfidSummaryResponse getRfidSummary(String rawRfidUid) {
        String normalizedUid = custodyService.normalizeRfid(rawRfidUid);
        String lookupUid = normalizedUid.isEmpty() ? (rawRfidUid != null ? rawRfidUid.trim().toUpperCase() : "") : normalizedUid;

        long scanCount = telemetryRepository.countByRfidUidIgnoreCase(lookupUid);
        long tamperEventCount = telemetryRepository.countByRfidUidIgnoreCaseAndVerificationStatus(
                lookupUid, VerificationStatus.UNAUTHORIZED_TAG_BREACH
        );
        Optional<TelemetryLog> latestOpt = telemetryRepository.findTop1ByRfidUidIgnoreCaseOrderByTimestampDesc(lookupUid);
        List<TelemetryLog> recentEntries = telemetryRepository.findByRfidUidIgnoreCaseOrderByTimestampDesc(
                lookupUid, PageRequest.of(0, 10)
        );
        List<TemperatureBreach> breaches = breachRepository.findByRfidUidOrderByStartTimeDesc(lookupUid);

        boolean hasCustodyContext = tamperEventCount > 0 || scanCount > 0;
        RfidValidityStatus validity = custodyService.classifyRfid(lookupUid, hasCustodyContext);
        boolean isValid = (validity == RfidValidityStatus.VALID);

        ProductBatch batch = latestOpt
                .map(l -> custodyService.getActiveBatch(l.getBatchId()))
                .orElseGet(() -> isValid ? custodyService.getActiveBatch(properties.getDefaultBatchId()) : null);

        List<BreachIntervalDto> intervals = breaches.stream()
                .map(this::toBreachDto)
                .collect(Collectors.toList());

        long totalBreachSeconds = breaches.stream()
                .mapToLong(TemperatureBreach::getDurationSeconds)
                .sum();
        boolean activeBreach = breaches.stream().anyMatch(TemperatureBreach::getActive);

        RfidSummaryResponse summary = new RfidSummaryResponse();
        summary.setRfidUid(lookupUid);
        summary.setLabel(custodyService.getTagLabel(lookupUid, hasCustodyContext));
        summary.setValidityStatus(validity);
        summary.setValid(isValid);
        summary.setScanCount(scanCount);
        summary.setTampered(!isValid && tamperEventCount > 0 || (batch != null && isValid && batch.getTampered()));
        summary.setThresholdMin(properties.getTemperature().getMin());
        summary.setThresholdMax(properties.getTemperature().getMax());
        summary.setEvmConnected(blockchainService.isEvmConnected());
        summary.setEvmVersion(blockchainService.getEvmClientVersion());
        summary.setLedgerStatus(latestOpt.map(TelemetryLog::getLedgerStatus).orElse(blockchainService.getLedgerStatus()));
        summary.setBreachCount(breaches.size());
        summary.setActiveBreach(activeBreach);
        summary.setTotalBreachSeconds(totalBreachSeconds);
        summary.setTotalBreachFormatted(DurationFormatter.formatSeconds(totalBreachSeconds));
        summary.setBreachIntervals(intervals);
        summary.setRecentLedgerEntries(recentEntries);

        if (batch != null) {
            summary.setBatchId(batch.getBatchId());
            summary.setProductName(batch.getProductName());
            summary.setCurrentHub(batch.getCurrentHub());
            summary.setCustodyStep(batch.getCustodyStep());
        }

        if (latestOpt.isPresent()) {
            TelemetryLog latest = latestOpt.get();
            summary.setLastSeen(latest.getTimestamp());
            summary.setLastSeenEpochMs(latest.getTimestampEpochMs());
            summary.setLastTemperature(latest.getTemperature());
            summary.setLastHumidity(latest.getHumidity());
            summary.setLastLocationName(latest.getLocationName());
            summary.setLastVerificationStatus(latest.getVerificationStatus());
            summary.setLatestTxHash(latest.getTxHash());
        } else if (batch != null && isValid) {
            summary.setLatestTxHash(batch.getLastTxHash());
        }

        return summary;
    }

    private BreachIntervalDto toBreachDto(TemperatureBreach b) {
        BreachIntervalDto dto = new BreachIntervalDto();
        dto.setId(b.getId());
        dto.setRfidUid(b.getRfidUid());
        dto.setBatchId(b.getBatchId());
        dto.setLocationName(b.getLocationName());
        dto.setStartTime(b.getStartTime());
        dto.setEndTime(b.getEndTime());
        dto.setStartTimeEpochMs(toEpochMs(b.getStartTime()));
        dto.setEndTimeEpochMs(toEpochMs(b.getEndTime()));
        dto.setDurationSeconds(b.getDurationSeconds());
        dto.setDurationFormatted(DurationFormatter.formatSeconds(b.getDurationSeconds()));
        dto.setPeakTemperature(b.getPeakTemperature());
        dto.setMinRecordedTemperature(b.getMinRecordedTemperature());
        dto.setMaxRecordedTemperature(b.getMaxRecordedTemperature());
        dto.setThresholdMin(b.getThresholdMin());
        dto.setThresholdMax(b.getThresholdMax());
        dto.setReadingCount(b.getReadingCount());
        dto.setActive(b.getActive());
        dto.setTxHash(b.getTxHash());
        return dto;
    }

    private Long toEpochMs(LocalDateTime dt) {
        if (dt == null) {
            return null;
        }
        return dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public List<TelemetryLog> getRecentTelemetryLogs() {
        return getRecentTelemetryLogs(DEFAULT_HISTORY_LIMIT, null, null);
    }

    public List<TelemetryLog> getRecentTelemetryLogs(int limit, String rfidUid, String batchId) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_HISTORY_LIMIT));
        PageRequest pageable = PageRequest.of(0, safeLimit);

        if (rfidUid != null && !rfidUid.trim().isEmpty()) {
            return telemetryRepository.findByRfidUidIgnoreCaseOrderByTimestampDesc(
                    custodyService.normalizeRfid(rfidUid), pageable
            );
        }
        if (batchId != null && !batchId.trim().isEmpty()) {
            return telemetryRepository.findByBatchIdOrderByTimestampDesc(batchId.trim(), pageable);
        }
        return telemetryRepository.findAllByOrderByTimestampDesc(pageable);
    }

    public List<TelemetryLog> getAllTelemetryLogs() {
        return telemetryRepository.findAllByOrderByTimestampDesc();
    }

    public Optional<TelemetryLog> getLatestTelemetry() {
        return telemetryRepository.findTop1ByOrderByTimestampDesc();
    }

    public Optional<TelemetryLog> getLatestTelemetry(String rfidUid, String batchId) {
        if (rfidUid != null && !rfidUid.trim().isEmpty()) {
            return telemetryRepository.findTop1ByRfidUidIgnoreCaseOrderByTimestampDesc(
                    custodyService.normalizeRfid(rfidUid)
            );
        }
        if (batchId != null && !batchId.trim().isEmpty()) {
            return telemetryRepository.findTop1ByBatchIdOrderByTimestampDesc(batchId.trim());
        }
        return telemetryRepository.findTop1ByOrderByTimestampDesc();
    }

    public long getTotalLogsCount() {
        return telemetryRepository.count();
    }

    public long getBreachCount() {
        return telemetryRepository.countByVerificationStatus(VerificationStatus.UNAUTHORIZED_TAG_BREACH) +
                telemetryRepository.countByVerificationStatus(VerificationStatus.THERMAL_BREACH);
    }

    public long getTemperatureBreachIntervalCount() {
        return breachRepository.count();
    }

    public long getActiveTemperatureBreachCount() {
        return breachRepository.countByActiveTrue();
    }

    public long getTotalTemperatureBreachSeconds() {
        return breachRepository.findAll().stream()
                .mapToLong(TemperatureBreach::getDurationSeconds)
                .sum();
    }
}
