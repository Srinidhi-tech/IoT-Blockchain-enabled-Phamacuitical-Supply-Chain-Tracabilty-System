package com.pharmatrace.service;

import com.pharmatrace.config.PharmaTraceProperties;
import com.pharmatrace.model.ProductBatch;
import com.pharmatrace.model.RfidValidityStatus;
import com.pharmatrace.model.VerificationStatus;
import com.pharmatrace.repository.ProductBatchRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class BatchCustodyService {

    private static final Logger log = LoggerFactory.getLogger(BatchCustodyService.class);

    public static final String HUB_MANUFACTURER = "Manufacturer Hub";
    public static final String HUB_DISTRIBUTOR = "Distributor Hub (College)";
    public static final String HUB_CONSUMER = "Consumer Hospital";

    public static final List<String> HUBS = List.of(
            HUB_MANUFACTURER,
            HUB_DISTRIBUTOR,
            HUB_CONSUMER
    );

    private static final Pattern HEX_UID_PATTERN = Pattern.compile("^[A-F0-9]{4,20}$");

    private final ProductBatchRepository batchRepository;
    private final PharmaTraceProperties properties;

    public BatchCustodyService(ProductBatchRepository batchRepository, PharmaTraceProperties properties) {
        this.batchRepository = batchRepository;
        this.properties = properties;
    }

    @PostConstruct
    @Transactional
    public void init() {
        String defaultBatchId = properties.getDefaultBatchId();
        Optional<ProductBatch> existing = batchRepository.findByBatchId(defaultBatchId);
        String primaryRfid = getPrimaryAuthorizedUid();

        if (existing.isEmpty()) {
            ProductBatch batch = new ProductBatch(
                    defaultBatchId,
                    properties.getDefaultProductName(),
                    primaryRfid,
                    HUB_MANUFACTURER,
                    1
            );
            batch.setLastTemperature(4.5);
            batch.setLastHumidity(45.0);
            batch.setLastStatus(VerificationStatus.AUTHENTIC_VERIFIED);
            batchRepository.save(batch);
            log.info("Initialized default pharmaceutical product batch: {} (Primary RFID: {})", defaultBatchId, primaryRfid);
        } else {
            ProductBatch batch = existing.get();
            if (!primaryRfid.equalsIgnoreCase(batch.getBoundRfidUid())) {
                batch.setBoundRfidUid(primaryRfid);
                batchRepository.save(batch);
                log.info("Synchronized batch bound RFID UID to primary authorized tag: {}", primaryRfid);
            }
        }
        log.info("Configured authorized RFID tags: {}", properties.getRfid().getAuthorizedUids());
    }

    public String getPrimaryAuthorizedUid() {
        List<String> authList = properties.getRfid().getAuthorizedUids();
        if (authList == null || authList.isEmpty()) {
            return "2AF52B07";
        }
        return normalizeRfid(authList.get(0));
    }

    public ProductBatch getActiveBatch(String batchId) {
        if (batchId != null && !batchId.trim().isEmpty()) {
            return batchRepository.findByBatchId(batchId.trim())
                    .orElseGet(this::getOrCreateDefaultBatch);
        }
        return getOrCreateDefaultBatch();
    }

    private ProductBatch getOrCreateDefaultBatch() {
        return batchRepository.findByBatchId(properties.getDefaultBatchId())
                .orElseGet(() -> {
                    ProductBatch batch = new ProductBatch(
                            properties.getDefaultBatchId(),
                            properties.getDefaultProductName(),
                            getPrimaryAuthorizedUid(),
                            HUB_MANUFACTURER,
                            1
                    );
                    return batchRepository.save(batch);
                });
    }

    /**
     * Classifies an incoming RFID UID strictly as VALID, INVALID, or TAMPER.
     * - VALID: matches the configured authorized RFID whitelist (default: 2AF52B07, 659A1707).
     * - TAMPER: explicitly listed in tamper-uids OR is a valid-format unregistered tag presented
     *           against an active custody batch (suspected card swap / clone attempt).
     * - INVALID: empty or malformed UID format that does not conform to hex tag formatting.
     */
    public RfidValidityStatus classifyRfid(String rfidUid, boolean hasActiveCustodyContext) {
        String normalized = normalizeRfid(rfidUid);
        if (normalized.isEmpty()) {
            return RfidValidityStatus.INVALID;
        }

        // Check configured authorized whitelist first
        if (properties.getRfid().getAuthorizedUids() != null) {
            for (String authorized : properties.getRfid().getAuthorizedUids()) {
                if (normalizeRfid(authorized).equalsIgnoreCase(normalized)) {
                    return RfidValidityStatus.VALID;
                }
            }
        }

        // Explicit tamper blacklist
        if (properties.getRfid().getTamperUids() != null) {
            for (String tamper : properties.getRfid().getTamperUids()) {
                if (normalizeRfid(tamper).equalsIgnoreCase(normalized)) {
                    return RfidValidityStatus.TAMPER;
                }
            }
        }

        // Malformed / non-hex identifier
        if (!HEX_UID_PATTERN.matcher(normalized).matches()) {
            return RfidValidityStatus.INVALID;
        }

        // Well-formed unregistered UID presented to a live batch signals possible tag swap / tamper
        return hasActiveCustodyContext ? RfidValidityStatus.TAMPER : RfidValidityStatus.INVALID;
    }

    /**
     * Determines whether an RFID UID is authorized according to the configured whitelist.
     */
    public boolean isRfidAuthorized(String rfidUid, ProductBatch batch) {
        return classifyRfid(rfidUid, batch != null) == RfidValidityStatus.VALID;
    }

    /**
     * Returns a human-readable label identifying known authorized tags.
     */
    public String getTagLabel(String rfidUid) {
        return getTagLabel(rfidUid, false);
    }

    public String getTagLabel(String rfidUid, boolean hasActiveCustodyContext) {
        String normalized = normalizeRfid(rfidUid);
        if (normalized.isEmpty()) {
            return "Empty Tag";
        }
        List<String> auth = properties.getRfid().getAuthorizedUids();
        if (auth != null) {
            for (int i = 0; i < auth.size(); i++) {
                if (normalizeRfid(auth.get(i)).equalsIgnoreCase(normalized)) {
                    String role = (i == 0) ? "Authorized Primary" : "Authorized Custodian";
                    return String.format("Tag %d (%s - %s)", i + 1, role, normalized);
                }
            }
        }
        RfidValidityStatus status = classifyRfid(rfidUid, hasActiveCustodyContext);
        return status == RfidValidityStatus.TAMPER
                ? "Suspected Tamper Tag (" + normalized + ")"
                : "Unregistered / Invalid Tag (" + normalized + ")";
    }

    public String normalizeRfid(String rfid) {
        if (rfid == null) {
            return "";
        }
        return rfid.replaceAll("[:\\s\\-_]", "").toUpperCase();
    }

    /**
     * Progresses custody to the next hub or sets the specific hub requested.
     */
    @Transactional
    public String advanceOrResolveHub(ProductBatch batch, String requestedLocation) {
        if (requestedLocation != null && !requestedLocation.trim().isEmpty()) {
            String trimmed = requestedLocation.trim().toLowerCase();
            if (trimmed.contains("distributor") || trimmed.contains("college") || trimmed.contains("transit")) {
                batch.setCurrentHub(HUB_DISTRIBUTOR);
                batch.setCustodyStep(2);
                return HUB_DISTRIBUTOR;
            } else if (trimmed.contains("consumer") || trimmed.contains("hospital") || trimmed.contains("clinic")) {
                batch.setCurrentHub(HUB_CONSUMER);
                batch.setCustodyStep(3);
                return HUB_CONSUMER;
            } else if (trimmed.contains("manufacturer") || trimmed.contains("plant") || trimmed.contains("origin")) {
                batch.setCurrentHub(HUB_MANUFACTURER);
                batch.setCustodyStep(1);
                return HUB_MANUFACTURER;
            }
        }

        // Preserve current hub on automated polls when no location transition is requested
        String current = batch.getCurrentHub();
        if (current != null && !current.isBlank()) {
            return current;
        }
        batch.setCustodyStep(1);
        batch.setCurrentHub(HUB_MANUFACTURER);
        return HUB_MANUFACTURER;
    }

    @Transactional
    public ProductBatch resetBatch(String batchId) {
        ProductBatch batch = getActiveBatch(batchId);
        batch.setCurrentHub(HUB_MANUFACTURER);
        batch.setCustodyStep(1);
        batch.setTampered(false);
        batch.setLastStatus(VerificationStatus.AUTHENTIC_VERIFIED);
        batch.setLastUpdated(LocalDateTime.now());
        return batchRepository.save(batch);
    }

    public double[] getHubCoordinates(String locationName) {
        if (locationName == null) {
            return new double[]{37.7749, -122.4194};
        }
        String lower = locationName.toLowerCase();
        if (lower.contains("distributor") || lower.contains("college")) {
            return new double[]{37.5485, -122.3186};
        } else if (lower.contains("consumer") || lower.contains("hospital")) {
            return new double[]{37.3382, -121.8863};
        } else {
            return new double[]{37.7749, -122.4194};
        }
    }
}
