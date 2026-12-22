package com.pharmatrace.controller;

import com.pharmatrace.config.PharmaTraceProperties;
import com.pharmatrace.model.ProductBatch;
import com.pharmatrace.model.TelemetryLog;
import com.pharmatrace.service.BatchCustodyService;
import com.pharmatrace.service.BlockchainNotarizationService;
import com.pharmatrace.service.TelemetryService;
import com.pharmatrace.util.DurationFormatter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/**
 * Controller serving the Thymeleaf Corporate Light Dashboard.
 */
@Controller
public class DashboardViewController {

    private final TelemetryService telemetryService;
    private final BatchCustodyService custodyService;
    private final BlockchainNotarizationService blockchainService;
    private final PharmaTraceProperties properties;

    public DashboardViewController(TelemetryService telemetryService,
                                   BatchCustodyService custodyService,
                                   BlockchainNotarizationService blockchainService,
                                   PharmaTraceProperties properties) {
        this.telemetryService = telemetryService;
        this.custodyService = custodyService;
        this.blockchainService = blockchainService;
        this.properties = properties;
    }

    @GetMapping("/")
    public String index(Model model) {
        ProductBatch activeBatch = custodyService.getActiveBatch(properties.getDefaultBatchId());
        TelemetryLog latestLog = telemetryService.getLatestTelemetry().orElse(null);
        List<TelemetryLog> recentLogs = telemetryService.getRecentTelemetryLogs(60, null, null);
        List<String> authTags = properties.getRfid().getAuthorizedUids();
        String tag1 = custodyService.getPrimaryAuthorizedUid();
        String tag2 = authTags.size() > 1 ? custodyService.normalizeRfid(authTags.get(1)) : "";
        long totalBreachSeconds = telemetryService.getTotalTemperatureBreachSeconds();

        model.addAttribute("batch", activeBatch);
        model.addAttribute("latestLog", latestLog);
        model.addAttribute("recentLogs", recentLogs);
        model.addAttribute("hubs", BatchCustodyService.HUBS);
        model.addAttribute("authorizedUids", authTags);
        model.addAttribute("primaryRfid", tag1);
        model.addAttribute("tag1Rfid", tag1);
        model.addAttribute("tag2Rfid", tag2);
        model.addAttribute("apiBaseUrl", properties.getApiBaseUrl());
        model.addAttribute("pollIntervalMs", properties.getPollIntervalMs());
        model.addAttribute("staleAfterSeconds", properties.getStaleAfterSeconds());
        model.addAttribute("evmConnected", blockchainService.isEvmConnected());
        model.addAttribute("ledgerStatus", blockchainService.getLedgerStatus());
        model.addAttribute("evmVersion", blockchainService.getEvmClientVersion());
        model.addAttribute("tempMin", properties.getTemperature().getMin());
        model.addAttribute("tempMax", properties.getTemperature().getMax());
        model.addAttribute("totalLogs", telemetryService.getTotalLogsCount());
        model.addAttribute("totalBreaches", telemetryService.getBreachCount());
        model.addAttribute("breachIntervalsCount", telemetryService.getTemperatureBreachIntervalCount());
        model.addAttribute("totalBreachFormatted", DurationFormatter.formatSeconds(totalBreachSeconds));

        return "index";
    }
}
