package com.pharmatrace.controller;

import com.pharmatrace.config.PharmaTraceProperties;
import com.pharmatrace.model.ProductBatch;
import com.pharmatrace.service.BatchCustodyService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * REST controller for batch custody lifecycle management, reset, and authorized tag discovery.
 */
@RestController
@RequestMapping("/api/batch")
public class BatchRestController {

    private final BatchCustodyService custodyService;
    private final PharmaTraceProperties properties;

    public BatchRestController(BatchCustodyService custodyService, PharmaTraceProperties properties) {
        this.custodyService = custodyService;
        this.properties = properties;
    }

    @GetMapping("/active")
    public ResponseEntity<ProductBatch> getActiveBatch(@RequestParam(required = false) String batchId) {
        return ResponseEntity.ok(custodyService.getActiveBatch(batchId));
    }

    @PostMapping("/reset")
    public ResponseEntity<ProductBatch> resetBatch(@RequestParam(required = false) String batchId) {
        String idToReset = (batchId != null && !batchId.trim().isEmpty())
                ? batchId.trim()
                : properties.getDefaultBatchId();
        return ResponseEntity.ok(custodyService.resetBatch(idToReset));
    }

    @GetMapping("/authorized-tags")
    public ResponseEntity<Map<String, Object>> getAuthorizedTags() {
        List<String> auth = properties.getRfid().getAuthorizedUids();
        String primary = custodyService.getPrimaryAuthorizedUid();
        String secondary = auth.size() > 1 ? custodyService.normalizeRfid(auth.get(1)) : "";

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("authorizedUids", auth);
        data.put("primaryAuthorizedUid", primary);
        data.put("tag1", primary);
        data.put("tag2", secondary);
        data.put("defaultBatchId", properties.getDefaultBatchId());
        data.put("hubs", BatchCustodyService.HUBS);
        return ResponseEntity.ok(data);
    }
}
