/**
 * PharmaTrace Hosted Enterprise Dashboard JavaScript
 * - Zero hardcoded Mac / LAN IPs: resolves a single configurable HTTPS base URL.
 * - Live 2000ms temperature polling with pause/resume, tab-visibility guard,
 *   AbortController overlap/timeout protection, and Live / Stale / Disconnected state.
 * - Rolling HTML5 Canvas temperature chart with safe threshold band & hover tooltip.
 * - RFID lookup & breach interval history view.
 */

const PHARMA_CONFIG = (() => {
    const serverCfg = window.PHARMATRACE_CONFIG || {};
    const metaBase = document.querySelector('meta[name="pharmatrace-api-base-url"]')?.getAttribute("content") || "";
    const queryBase = new URLSearchParams(window.location.search).get("apiBase") || "";
    const globalBase = window.PHARMATRACE_API_BASE_URL || "";

    // Allow http(s) origin override safely via query param, global variable, meta tag, or server config
    const rawBase = queryBase || globalBase || metaBase || serverCfg.apiBaseUrl || "";
    const normalizedBase = /^https?:\/\//i.test(rawBase.trim())
        ? rawBase.trim().replace(/\/+$/, "")
        : "";

    return {
        apiBaseUrl: normalizedBase,
        pollIntervalMs: Number(serverCfg.pollIntervalMs) || 2000,
        staleAfterSeconds: Number(serverCfg.staleAfterSeconds) || 8,
        tempMin: serverCfg.tempMin !== undefined ? Number(serverCfg.tempMin) : 2.0,
        tempMax: serverCfg.tempMax !== undefined ? Number(serverCfg.tempMax) : 8.0,
        defaultBatchId: serverCfg.defaultBatchId || "VAX-B4920-COVID19",
        primaryRfid: serverCfg.primaryRfid || "2AF52B07",
        secondaryRfid: serverCfg.secondaryRfid || "659A1707",
        authorizedUids: Array.isArray(serverCfg.authorizedUids) ? serverCfg.authorizedUids : []
    };
})();

function apiUrl(path) {
    return `${PHARMA_CONFIG.apiBaseUrl}${path}`;
}

const POLL_TIMEOUT_MS = 4500;
const HISTORY_LIMIT = 60;

let activeTab = "overview";
let isPollingPaused = false;
let isTabHidden = false;
let pollTimerId = null;
let inFlightController = null;
let isPollInFlight = false;
let lastSuccessMs = 0;
let lastReadingEpochMs = null;
let serverClockOffsetMs = 0;
let latestRfidUid = PHARMA_CONFIG.primaryRfid;
let inspectedRfidUid = PHARMA_CONFIG.primaryRfid;
let liveRfidFilter = "";
let rollingHistory = [];
let chartPoints = [];
let connectionState = "LIVE"; // LIVE | STALE | DISCONNECTED | PAUSED

document.addEventListener("DOMContentLoaded", () => {
    initApiDisplay();
    initClock();
    initFilterOptions();
    initChartHover();
    setupEventHandlers();
    setupVisibilityGuard();
    loadRuntimeConfig().finally(() => {
        pollOnce(false);
        inspectRfid(PHARMA_CONFIG.primaryRfid, false);
        scheduleNextPoll();
    });
});

function initApiDisplay() {
    const baseDisplay = document.getElementById("resolved-api-base-display");
    const curlDisplay = document.getElementById("dynamic-curl-example");
    const effectiveOrigin = PHARMA_CONFIG.apiBaseUrl || window.location.origin;

    if (baseDisplay) {
        baseDisplay.textContent = PHARMA_CONFIG.apiBaseUrl || `${window.location.origin} (same-origin)`;
    }
    if (curlDisplay) {
        curlDisplay.textContent =
`curl -X POST ${effectiveOrigin}/api/telemetry \\
  -H "Content-Type: application/json" \\
  -d '{"rfidUid": "${PHARMA_CONFIG.primaryRfid}", "batchId": "${PHARMA_CONFIG.defaultBatchId}", "temperature": 4.5, "humidity": 45.2, "locationName": "Distributor Hub (College)"}'`;
    }
    const intervalLabel = document.getElementById("poll-interval-label");
    if (intervalLabel) intervalLabel.textContent = String(PHARMA_CONFIG.pollIntervalMs);
}

function initClock() {
    const clockEl = document.getElementById("live-clock");
    const tick = () => {
        const now = new Date();
        if (clockEl) clockEl.textContent = now.toLocaleTimeString();
        updateReadingAgeLabel();
    };
    tick();
    setInterval(tick, 1000);
}

function initFilterOptions() {
    const select = document.getElementById("live-rfid-filter");
    if (!select) return;
    // Keep first "All Tags" option, append authorized UIDs
    PHARMA_CONFIG.authorizedUids.forEach(uid => {
        if ([...select.options].some(o => o.value === uid)) return;
        const opt = document.createElement("option");
        opt.value = uid;
        opt.textContent = `RFID: ${uid}`;
        select.appendChild(opt);
    });
}

async function loadRuntimeConfig() {
    try {
        const res = await fetchWithTimeout(apiUrl("/api/config"), 3500);
        if (!res.ok) return;
        const cfg = await res.json();
        if (typeof cfg.tempMin === "number") PHARMA_CONFIG.tempMin = cfg.tempMin;
        if (typeof cfg.tempMax === "number") PHARMA_CONFIG.tempMax = cfg.tempMax;
        if (typeof cfg.pollIntervalMs === "number" && cfg.pollIntervalMs >= 1000) {
            PHARMA_CONFIG.pollIntervalMs = cfg.pollIntervalMs;
        }
        if (typeof cfg.staleAfterSeconds === "number" && cfg.staleAfterSeconds > 0) {
            PHARMA_CONFIG.staleAfterSeconds = cfg.staleAfterSeconds;
        }
        if (Array.isArray(cfg.authorizedUids)) {
            PHARMA_CONFIG.authorizedUids = cfg.authorizedUids;
            initFilterOptions();
        }
        const label = document.getElementById("poll-interval-label");
        if (label) label.textContent = String(PHARMA_CONFIG.pollIntervalMs);
        const thr = document.getElementById("live-kpi-threshold");
        if (thr) thr.textContent = `${PHARMA_CONFIG.tempMin.toFixed(1)} – ${PHARMA_CONFIG.tempMax.toFixed(1)} °C`;
        const rfidThr = document.getElementById("rfid-threshold-badge");
        if (rfidThr) rfidThr.textContent = `${PHARMA_CONFIG.tempMin.toFixed(1)}°C – ${PHARMA_CONFIG.tempMax.toFixed(1)}°C`;
    } catch (e) {
        // Non-fatal; defaults already loaded
    }
}

function setupVisibilityGuard() {
    const visNote = document.getElementById("live-visibility-note");
    document.addEventListener("visibilitychange", () => {
        isTabHidden = document.hidden;
        if (isTabHidden) {
            abortInFlight();
            clearTimeout(pollTimerId);
            pollTimerId = null;
            if (visNote) visNote.textContent = "(Paused while tab hidden)";
        } else {
            if (visNote) visNote.textContent = "";
            if (!isPollingPaused) {
                pollOnce(false).finally(() => scheduleNextPoll());
            }
        }
    });
}

function switchTab(tabName) {
    activeTab = tabName;
    document.querySelectorAll(".tab-btn").forEach(btn => {
        btn.classList.toggle("active", btn.dataset.tab === tabName);
    });
    document.querySelectorAll(".tab-panel").forEach(panel => {
        panel.classList.toggle("active", panel.id === `panel-${tabName}`);
    });
    if (tabName === "live-temp") {
        // Ensure crisp canvas sizing after panel becomes visible
        requestAnimationFrame(() => drawLiveChart(rollingHistory));
    }
    if (tabName === "rfid-lookup" && inspectedRfidUid) {
        inspectRfid(inspectedRfidUid, false);
    }
}

function scheduleNextPoll() {
    clearTimeout(pollTimerId);
    if (isPollingPaused || isTabHidden) return;
    pollTimerId = setTimeout(async () => {
        await pollOnce(false);
        scheduleNextPoll();
    }, PHARMA_CONFIG.pollIntervalMs);
}

function abortInFlight() {
    if (inFlightController) {
        try {
            inFlightController.abort();
        } catch (_) {}
        inFlightController = null;
    }
    isPollInFlight = false;
}

function togglePolling() {
    isPollingPaused = !isPollingPaused;
    const btnTop = document.getElementById("toggle-polling-btn");
    const btnLive = document.getElementById("live-pause-btn");

    if (isPollingPaused) {
        abortInFlight();
        clearTimeout(pollTimerId);
        pollTimerId = null;
        if (btnTop) btnTop.textContent = "Resume Stream";
        if (btnLive) btnLive.textContent = "Resume";
        setConnectionStatus("PAUSED", "PAUSED");
    } else {
        if (btnTop) btnTop.textContent = "Pause Stream";
        if (btnLive) btnLive.textContent = "Pause";
        pollOnce(false).finally(() => scheduleNextPoll());
    }
}

async function forceSyncNow() {
    await pollOnce(true);
    if (activeTab === "rfid-lookup" && inspectedRfidUid) {
        await inspectRfid(inspectedRfidUid, false);
    }
    if (!isPollingPaused && !isTabHidden) {
        scheduleNextPoll();
    }
}

function onLiveFilterChange() {
    const select = document.getElementById("live-rfid-filter");
    liveRfidFilter = select ? select.value.trim() : "";
    forceSyncNow();
}

async function fetchWithTimeout(url, timeoutMs, externalSignal) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    const onExternalAbort = () => controller.abort();
    if (externalSignal) {
        if (externalSignal.aborted) controller.abort();
        else externalSignal.addEventListener("abort", onExternalAbort, { once: true });
    }
    try {
        return await fetch(url, { signal: controller.signal, cache: "no-store" });
    } finally {
        clearTimeout(timer);
        if (externalSignal) {
            externalSignal.removeEventListener("abort", onExternalAbort);
        }
    }
}

async function pollOnce(isManual) {
    if (isPollInFlight) {
        if (!isManual) return; // Overlap protection
        abortInFlight();
    }

    isPollInFlight = true;
    const controller = new AbortController();
    inFlightController = controller;

    const filterQs = liveRfidFilter ? `&rfidUid=${encodeURIComponent(liveRfidFilter)}` : "";
    const latestQs = liveRfidFilter ? `?rfidUid=${encodeURIComponent(liveRfidFilter)}` : "";

    try {
        const [batchRes, latestRes, historyRes, statsRes] = await Promise.all([
            fetchWithTimeout(apiUrl("/api/batch/active"), POLL_TIMEOUT_MS, controller.signal),
            fetchWithTimeout(apiUrl(`/api/telemetry/latest${latestQs}`), POLL_TIMEOUT_MS, controller.signal),
            fetchWithTimeout(apiUrl(`/api/telemetry/history?limit=${HISTORY_LIMIT}${filterQs}`), POLL_TIMEOUT_MS, controller.signal),
            fetchWithTimeout(apiUrl("/api/telemetry/stats"), POLL_TIMEOUT_MS, controller.signal)
        ]);

        if (!batchRes.ok && !historyRes.ok && !statsRes.ok) {
            throw new Error("Backend endpoints returned non-OK status");
        }

        lastSuccessMs = Date.now();

        if (batchRes.ok) {
            updateBatchUI(await batchRes.json());
        }

        let latest = null;
        if (latestRes.status === 200) {
            latest = await latestRes.json();
            if (typeof latest.serverTimeEpochMs === "number") {
                serverClockOffsetMs = latest.serverTimeEpochMs - Date.now();
            }
            if (typeof latest.timestampEpochMs === "number") {
                lastReadingEpochMs = latest.timestampEpochMs;
            }
            if (latest.rfidUid) {
                latestRfidUid = latest.rfidUid;
            }
            updateLatestTelemetryUI(latest);
        } else if (latestRes.status === 204) {
            lastReadingEpochMs = null;
        }

        if (historyRes.ok) {
            const history = await historyRes.json();
            rollingHistory = Array.isArray(history) ? history : [];
            updateAuditTableUI(rollingHistory);
            updateLiveReadingsTable(rollingHistory);
            if (activeTab === "live-temp") {
                drawLiveChart(rollingHistory);
            }
        }

        if (statsRes.ok) {
            const stats = await statsRes.json();
            if (typeof stats.serverTimeEpochMs === "number") {
                serverClockOffsetMs = stats.serverTimeEpochMs - Date.now();
            }
            updateStatsUI(stats);
        }

        // Refresh RFID summary seamlessly if viewing that tag
        if (activeTab === "rfid-lookup" && inspectedRfidUid && !controller.signal.aborted) {
            fetchRfidSummaryQuietly(inspectedRfidUid, controller.signal);
        }

        evaluateFreshnessStatus();
    } catch (err) {
        if (err && err.name === "AbortError") {
            return;
        }
        console.error("PharmaTrace polling error:", err);
        setConnectionStatus("DISCONNECTED", "DISCONNECTED");
    } finally {
        if (inFlightController === controller) {
            inFlightController = null;
        }
        isPollInFlight = false;
    }
}

function evaluateFreshnessStatus() {
    if (isPollingPaused) {
        setConnectionStatus("PAUSED", "PAUSED");
        return;
    }
    if (lastReadingEpochMs === null) {
        setConnectionStatus("STALE", "NO DATA");
        return;
    }
    const approxServerNow = Date.now() + serverClockOffsetMs;
    const ageSec = Math.max(0, Math.floor((approxServerNow - lastReadingEpochMs) / 1000));
    if (ageSec <= PHARMA_CONFIG.staleAfterSeconds) {
        setConnectionStatus("LIVE", "LIVE");
    } else {
        setConnectionStatus("STALE", `STALE (${formatShortAge(ageSec)})`);
    }
    updateReadingAgeLabel();
}

function updateReadingAgeLabel() {
    const el = document.getElementById("live-reading-age");
    if (!el) return;
    if (lastReadingEpochMs === null) {
        el.textContent = "No readings yet";
        return;
    }
    const approxServerNow = Date.now() + serverClockOffsetMs;
    const ageSec = Math.max(0, Math.floor((approxServerNow - lastReadingEpochMs) / 1000));
    el.textContent = `${formatShortAge(ageSec)} ago`;
    if (connectionState === "LIVE" && !isPollingPaused && ageSec > PHARMA_CONFIG.staleAfterSeconds) {
        setConnectionStatus("STALE", `STALE (${formatShortAge(ageSec)})`);
    }
}

function setConnectionStatus(state, label) {
    connectionState = state;
    const pairs = [
        { pill: document.getElementById("connection-status-pill"), dot: document.getElementById("polling-indicator"), text: document.getElementById("connection-status-text") },
        { pill: document.getElementById("live-view-status-pill"), dot: document.getElementById("live-view-dot"), text: document.getElementById("live-view-status-text") }
    ];

    pairs.forEach(({ pill, dot, text }) => {
        if (!pill || !dot || !text) return;
        pill.className = "status-pill";
        dot.className = "pulse-dot";
        if (state === "LIVE") {
            pill.classList.add("online");
        } else if (state === "STALE") {
            pill.classList.add("stale");
            dot.classList.add("amber");
        } else if (state === "DISCONNECTED") {
            pill.classList.add("disconnected");
            dot.classList.add("red");
        } else {
            pill.classList.add("paused");
            dot.classList.add("gray");
        }
        text.textContent = label;
    });
}

function updateBatchUI(batch) {
    if (!batch) return;
    const batchIdEl = document.getElementById("batch-id-val");
    if (batchIdEl) batchIdEl.textContent = batch.batchId || "—";
    const prodNameEl = document.getElementById("product-name-val");
    if (prodNameEl) prodNameEl.textContent = batch.productName || "Pharmaceutical Product";
    const currentHubEl = document.getElementById("current-hub-val");
    if (currentHubEl) currentHubEl.textContent = batch.currentHub || "Manufacturer Hub";

    const currentStep = batch.custodyStep || 1;
    for (let i = 1; i <= 3; i++) {
        const stepEl = document.getElementById(`stepper-step-${i}`);
        if (!stepEl) continue;
        stepEl.classList.remove("completed", "active");
        const marker = stepEl.querySelector(".step-marker");
        if (i < currentStep) {
            stepEl.classList.add("completed");
            if (marker) marker.innerHTML = "&#10003;";
        } else if (i === currentStep) {
            stepEl.classList.add("active");
            if (marker) marker.textContent = String(i);
        } else if (marker) {
            marker.textContent = String(i);
        }
    }
}

function updateLatestTelemetryUI(log) {
    if (!log) return;

    const minT = typeof log.thresholdMin === "number" ? log.thresholdMin : PHARMA_CONFIG.tempMin;
    const maxT = typeof log.thresholdMax === "number" ? log.thresholdMax : PHARMA_CONFIG.tempMax;
    const tempVal = Number(log.temperature);
    const humVal = Number(log.humidity);
    const isOut = tempVal < minT || tempVal > maxT;
    const validity = log.rfidValidity || (log.verificationStatus === "UNAUTHORIZED_TAG_BREACH" ? "TAMPER" : "VALID");

    // 1. Shared Verification Banner
    const banner = document.getElementById("verification-banner");
    const bannerIcon = document.getElementById("banner-icon");
    const bannerTitle = document.getElementById("banner-title");
    const bannerDesc = document.getElementById("banner-desc");
    const buzzerPill = document.getElementById("buzzer-pill");
    const ledPill = document.getElementById("led-pill");

    if (banner) {
        banner.className = "verification-banner";
        if (log.verificationStatus === "UNAUTHORIZED_TAG_BREACH") {
            banner.classList.add("tamper-breach");
            if (bannerIcon) bannerIcon.textContent = "🚨";
            if (bannerTitle) bannerTitle.textContent = `SECURITY ALERT: ${validity} RFID TAG DETECTED`;
            if (bannerDesc) bannerDesc.textContent = log.notes || `Tag [${log.rfidUid}] rejected. Active buzzer engaged.`;
        } else if (log.verificationStatus === "THERMAL_BREACH" || isOut) {
            banner.classList.add("thermal-breach");
            if (bannerIcon) bannerIcon.textContent = "⚠️";
            if (bannerTitle) bannerTitle.textContent = "THERMAL BREACH ALERT: TEMPERATURE OUT OF THRESHOLD";
            if (bannerDesc) bannerDesc.textContent = log.notes || `${tempVal.toFixed(1)}°C outside ${minT.toFixed(1)}°C – ${maxT.toFixed(1)}°C.`;
        } else {
            banner.classList.add("authentic");
            if (bannerIcon) bannerIcon.textContent = "🛡️";
            if (bannerTitle) bannerTitle.textContent = "VALID RFID VERIFIED — CUSTODY CHAIN SECURE";
            if (bannerDesc) bannerDesc.textContent = log.notes || `Tag [${log.rfidUid}] verified at ${log.locationName}.`;
        }
    }

    if (buzzerPill) {
        if (log.buzzerActive) {
            buzzerPill.className = "actuator-pill buzzer-active";
            buzzerPill.innerHTML = "<span>🔊</span> Buzzer: ACTIVE ALARM";
        } else {
            buzzerPill.className = "actuator-pill";
            buzzerPill.innerHTML = "<span>🔇</span> Buzzer: SILENT";
        }
    }

    if (ledPill) {
        const color = (log.ledColor || (log.buzzerActive ? "RED" : "GREEN")).toUpperCase();
        ledPill.className = color === "RED" ? "actuator-pill led-red" : "actuator-pill led-green";
        ledPill.innerHTML = color === "RED" ? "<span>🔴</span> LED: RED" : "<span>🟢</span> LED: GREEN";
    }

    // 2. Overview Temp & Humidity Card
    const tempEl = document.getElementById("temp-readout-val");
    if (tempEl) {
        tempEl.textContent = tempVal.toFixed(1);
        tempEl.className = isOut ? "temp-value breach" : "temp-value";
    }
    const humEl = document.getElementById("humidity-readout-val");
    if (humEl) humEl.textContent = `${humVal.toFixed(1)}%`;

    const gaugeMin = Math.min(0, Math.floor(minT - 4));
    const gaugeMax = Math.max(12, Math.ceil(maxT + 4));
    const span = gaugeMax - gaugeMin || 12;
    const clampedTemp = Math.max(gaugeMin, Math.min(gaugeMax, tempVal));
    const needleEl = document.getElementById("gauge-needle");
    if (needleEl) {
        needleEl.style.left = `calc(${((clampedTemp - gaugeMin) / span) * 100}% - 2px)`;
    }
    const bracketEl = document.getElementById("gauge-safe-bracket");
    if (bracketEl) {
        const leftPct = Math.max(0, ((minT - gaugeMin) / span) * 100);
        const widthPct = Math.max(0, ((maxT - minT) / span) * 100);
        bracketEl.style.left = `${leftPct}%`;
        bracketEl.style.width = `${widthPct}%`;
    }
    const gminEl = document.getElementById("gauge-min-label");
    const gmaxEl = document.getElementById("gauge-max-label");
    if (gminEl) gminEl.textContent = `${gaugeMin}°C`;
    if (gmaxEl) gmaxEl.textContent = `${gaugeMax}°C`;

    // 3. Overview Ledger Hash
    const hashEl = document.getElementById("latest-txhash-val");
    if (hashEl && log.txHash) hashEl.textContent = log.txHash;
    const ledgerBadge = document.getElementById("ledger-mode-badge");
    if (ledgerBadge && log.ledgerStatus) ledgerBadge.textContent = log.ledgerStatus;

    // 4. Live Temperature KPIs
    const lkTemp = document.getElementById("live-kpi-temp");
    const lkTempState = document.getElementById("live-kpi-temp-state");
    if (lkTemp) {
        lkTemp.textContent = `${tempVal.toFixed(1)} °C`;
        lkTemp.className = `kpi-metric ${isOut ? "breach" : "ok"}`;
    }
    if (lkTempState) {
        lkTempState.textContent = isOut
            ? (tempVal > maxT ? `Above max (+${(tempVal - maxT).toFixed(1)}°C)` : `Below min (-${(minT - tempVal).toFixed(1)}°C)`)
            : `Within safe band (${minT.toFixed(1)}–${maxT.toFixed(1)}°C)`;
    }

    const lkHum = document.getElementById("live-kpi-humidity");
    if (lkHum) lkHum.textContent = `${humVal.toFixed(1)}%`;

    const lkActive = document.getElementById("live-kpi-active-breach");
    const lkBuzzer = document.getElementById("live-kpi-buzzer-state");
    if (lkActive) {
        lkActive.textContent = log.activeBreach ? "ACTIVE" : "NONE";
        lkActive.className = `kpi-metric ${log.activeBreach ? "breach" : "ok"}`;
    }
    if (lkBuzzer) {
        lkBuzzer.textContent = log.buzzerActive ? `Buzzer ON • LED ${log.ledColor || "RED"}` : `Buzzer silent • LED ${log.ledColor || "GREEN"}`;
    }

    const lkSum = document.getElementById("live-kpi-breach-summary");
    if (lkSum) {
        const bCount = log.breachCount ?? 0;
        const bFmt = log.totalBreachFormatted || formatDuration(log.totalBreachSeconds || 0);
        lkSum.textContent = `${bCount} / ${bFmt}`;
    }
}

function updateStatsUI(stats) {
    const totalCountEl = document.getElementById("total-logs-count");
    if (totalCountEl && stats.totalLogs !== undefined) totalCountEl.textContent = stats.totalLogs;
    const breachCountEl = document.getElementById("total-breaches-count");
    if (breachCountEl && stats.totalBreaches !== undefined) breachCountEl.textContent = stats.totalBreaches;
    const ovInt = document.getElementById("overview-breach-intervals");
    if (ovInt && stats.temperatureBreachIntervals !== undefined) ovInt.textContent = stats.temperatureBreachIntervals;
    const ovDur = document.getElementById("overview-breach-duration");
    if (ovDur && stats.totalBreachFormatted) ovDur.textContent = stats.totalBreachFormatted;

    const evmPill = document.getElementById("evm-status-pill");
    if (evmPill) {
        if (stats.evmConnected) {
            evmPill.className = "status-pill online";
            evmPill.innerHTML = `<span class="pulse-dot"></span> Ledger: ON_CHAIN`;
        } else {
            evmPill.className = "status-pill evm-standby";
            evmPill.innerHTML = `<span class="pulse-dot"></span> Ledger: EVM Standby (Keccak-256)`;
        }
    }
}

function validityBadgeHtml(validity) {
    const v = (validity || "INVALID").toUpperCase();
    if (v === "VALID") return `<span class="badge badge-success">VALID</span>`;
    if (v === "TAMPER") return `<span class="badge badge-danger">TAMPER</span>`;
    return `<span class="badge badge-warning">INVALID</span>`;
}

function updateAuditTableUI(logs) {
    const tbody = document.getElementById("audit-table-body");
    if (!tbody || !Array.isArray(logs)) return;

    if (logs.length === 0) {
        tbody.innerHTML = `<tr><td colspan="9" style="text-align:center; color:#94a3b8; padding:2rem;">No telemetry logs recorded yet.</td></tr>`;
        return;
    }

    tbody.innerHTML = logs.map(item => {
        const temp = Number(item.temperature);
        const hum = Number(item.humidity);
        const minT = typeof item.thresholdMin === "number" ? item.thresholdMin : PHARMA_CONFIG.tempMin;
        const maxT = typeof item.thresholdMax === "number" ? item.thresholdMax : PHARMA_CONFIG.tempMax;
        const isOut = temp < minT || temp > maxT;

        let statusBadge = `<span class="badge badge-success">&#10003; Authentic</span>`;
        if (item.verificationStatus === "UNAUTHORIZED_TAG_BREACH") {
            statusBadge = `<span class="badge badge-danger">&#9888; Unauth / Tamper</span>`;
        } else if (item.verificationStatus === "THERMAL_BREACH") {
            statusBadge = `<span class="badge badge-danger">&#9888; Thermal Breach</span>`;
        }

        const actuatorBadge = item.buzzerActive
            ? `<span class="badge badge-danger">Buzzer ON | ${escapeHtml(item.ledColor || "RED")}</span>`
            : `<span class="badge badge-success">Buzzer OFF | ${escapeHtml(item.ledColor || "GREEN")}</span>`;

        const formattedTime = formatDateTime(item.timestamp);
        const truncatedHash = item.txHash && item.txHash.length > 20
            ? `${item.txHash.substring(0, 10)}...${item.txHash.substring(item.txHash.length - 8)}`
            : (item.txHash || "—");

        return `
            <tr>
                <td style="font-weight:500; font-size:0.78rem; white-space:nowrap;">${formattedTime}</td>
                <td><span style="font-weight:600;">${escapeHtml(item.locationName || "—")}</span></td>
                <td class="mono-cell">${escapeHtml(item.batchId || "—")}</td>
                <td><button type="button" class="uid-link-btn" onclick="inspectRfid('${escapeAttr(item.rfidUid || "")}')">${escapeHtml(item.rfidUid || "—")}</button></td>
                <td>${validityBadgeHtml(item.rfidValidity)}</td>
                <td style="white-space:nowrap;">
                    <span style="font-weight:700; color:${isOut ? "#dc2626" : "#166534"};">${temp.toFixed(1)}°C</span>
                    <span style="color:#64748b; font-size:0.75rem;">(${hum.toFixed(1)}%)</span>
                </td>
                <td>${statusBadge}</td>
                <td style="white-space:nowrap;">${actuatorBadge}</td>
                <td class="mono-cell" style="color:#0284c7; white-space:nowrap;" title="${escapeHtml(item.txHash || "")}">
                    ${escapeHtml(truncatedHash)}
                    <button class="copy-btn" onclick="copyToClipboard('${escapeAttr(item.txHash || "")}', this)" style="margin-left:0.25rem;">Copy</button>
                </td>
            </tr>
        `;
    }).join("");
}

function updateLiveReadingsTable(logs) {
    const tbody = document.getElementById("live-readings-tbody");
    const countEl = document.getElementById("live-readings-count");
    if (countEl) countEl.textContent = String(logs.length);
    if (!tbody) return;

    if (logs.length === 0) {
        tbody.innerHTML = `<tr><td colspan="7" style="text-align:center; color:#94a3b8; padding:1.5rem;">No readings yet.</td></tr>`;
        return;
    }

    tbody.innerHTML = logs.map(item => {
        const temp = Number(item.temperature);
        const hum = Number(item.humidity);
        const minT = typeof item.thresholdMin === "number" ? item.thresholdMin : PHARMA_CONFIG.tempMin;
        const maxT = typeof item.thresholdMax === "number" ? item.thresholdMax : PHARMA_CONFIG.tempMax;
        const isOut = temp < minT || temp > maxT;
        return `
            <tr>
                <td style="white-space:nowrap; font-size:0.78rem;">${formatDateTime(item.timestamp)}</td>
                <td style="font-weight:700; color:${isOut ? "#dc2626" : "#059669"};">${temp.toFixed(1)}°C</td>
                <td>${hum.toFixed(1)}%</td>
                <td><button type="button" class="uid-link-btn" onclick="inspectRfid('${escapeAttr(item.rfidUid || "")}')">${escapeHtml(item.rfidUid || "—")}</button></td>
                <td>${validityBadgeHtml(item.rfidValidity)}</td>
                <td>${isOut ? `<span class="badge badge-danger">OUT OF RANGE</span>` : `<span class="badge badge-success">IN RANGE</span>`}</td>
                <td>${escapeHtml(item.locationName || "—")}</td>
            </tr>
        `;
    }).join("");
}

/* ==========================================================================
   Rolling HTML5 Canvas Temperature Chart (No external CDN dependency)
   ========================================================================== */
function drawLiveChart(logsNewestFirst) {
    const canvas = document.getElementById("live-temp-chart");
    const emptyMsg = document.getElementById("chart-empty-msg");
    if (!canvas) return;
    const rect = canvas.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0) return;

    const dpr = window.devicePixelRatio || 1;
    canvas.width = Math.round(rect.width * dpr);
    canvas.height = Math.round(rect.height * dpr);

    const ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    const w = rect.width;
    const h = rect.height;
    ctx.clearRect(0, 0, w, h);

    const data = Array.isArray(logsNewestFirst) ? [...logsNewestFirst].reverse() : [];
    if (data.length === 0) {
        if (emptyMsg) emptyMsg.style.display = "flex";
        chartPoints = [];
        return;
    }
    if (emptyMsg) emptyMsg.style.display = "none";

    const pad = { top: 20, right: 20, bottom: 32, left: 48 };
    const cw = w - pad.left - pad.right;
    const ch = h - pad.top - pad.bottom;

    const minT = PHARMA_CONFIG.tempMin;
    const maxT = PHARMA_CONFIG.tempMax;
    const temps = data.map(d => Number(d.temperature));
    let yMin = Math.min(minT - 1.5, ...temps, 0);
    let yMax = Math.max(maxT + 1.5, ...temps, 10);
    if (yMax - yMin < 4) {
        yMin -= 2;
        yMax += 2;
    }
    yMin = Math.floor(yMin);
    yMax = Math.ceil(yMax);

    const yToPx = val => pad.top + ((yMax - val) / (yMax - yMin)) * ch;
    const xToPx = idx => data.length === 1 ? pad.left + cw / 2 : pad.left + (idx / (data.length - 1)) * cw;

    // Safe threshold band shading
    const ySafeTop = yToPx(maxT);
    const ySafeBot = yToPx(minT);
    ctx.fillStyle = "rgba(16, 185, 129, 0.13)";
    ctx.fillRect(pad.left, ySafeTop, cw, Math.max(0, ySafeBot - ySafeTop));

    // Horizontal grid lines + Y-axis labels
    const ticks = 5;
    ctx.strokeStyle = "#e2e8f0";
    ctx.lineWidth = 1;
    ctx.fillStyle = "#64748b";
    ctx.font = "11px -apple-system, BlinkMacSystemFont, Segoe UI, sans-serif";
    ctx.textAlign = "right";
    ctx.textBaseline = "middle";
    for (let i = 0; i <= ticks; i++) {
        const val = yMin + ((yMax - yMin) * i) / ticks;
        const y = yToPx(val);
        ctx.beginPath();
        ctx.moveTo(pad.left, y);
        ctx.lineTo(pad.left + cw, y);
        ctx.stroke();
        ctx.fillText(`${val.toFixed(0)}°C`, pad.left - 8, y);
    }

    // Threshold dashed lines
    ctx.save();
    ctx.setLineDash([5, 4]);
    ctx.strokeStyle = "#10b981";
    ctx.lineWidth = 1.25;
    [minT, maxT].forEach(bound => {
        const y = yToPx(bound);
        ctx.beginPath();
        ctx.moveTo(pad.left, y);
        ctx.lineTo(pad.left + cw, y);
        ctx.stroke();
    });
    ctx.restore();

    // Temperature line path
    ctx.beginPath();
    ctx.strokeStyle = "#2563eb";
    ctx.lineWidth = 2.2;
    ctx.lineJoin = "round";
    data.forEach((d, i) => {
        const x = xToPx(i);
        const y = yToPx(Number(d.temperature));
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
    });
    ctx.stroke();

    // Points
    chartPoints = data.map((d, i) => {
        const t = Number(d.temperature);
        const x = xToPx(i);
        const y = yToPx(t);
        const breach = t < minT || t > maxT;
        ctx.beginPath();
        ctx.arc(x, y, breach ? 4.5 : 3.2, 0, Math.PI * 2);
        ctx.fillStyle = breach ? "#dc2626" : "#2563eb";
        ctx.fill();
        ctx.strokeStyle = "#ffffff";
        ctx.lineWidth = 1.2;
        ctx.stroke();
        return { x, y, raw: d, breach };
    });

    // X-axis first/middle/last timestamps
    ctx.fillStyle = "#64748b";
    ctx.font = "10px -apple-system, BlinkMacSystemFont, Segoe UI, sans-serif";
    ctx.textBaseline = "top";
    const labelIndices = data.length === 1 ? [0] : data.length === 2 ? [0, 1] : [0, Math.floor((data.length - 1) / 2), data.length - 1];
    labelIndices.forEach(idx => {
        const d = data[idx];
        const ts = d.timestamp ? d.timestamp.replace("T", " ").substring(11, 19) : "";
        ctx.textAlign = idx === 0 ? "left" : idx === data.length - 1 ? "right" : "center";
        ctx.fillText(ts, xToPx(idx), h - 18);
    });
}

function initChartHover() {
    const canvas = document.getElementById("live-temp-chart");
    const tooltip = document.getElementById("chart-tooltip");
    if (!canvas || !tooltip) return;

    canvas.addEventListener("mousemove", e => {
        if (chartPoints.length === 0) return;
        const rect = canvas.getBoundingClientRect();
        const mx = e.clientX - rect.left;
        const my = e.clientY - rect.top;

        let nearest = null;
        let minDist = 28;
        for (const p of chartPoints) {
            const dist = Math.hypot(p.x - mx, p.y - my);
            if (dist < minDist) {
                minDist = dist;
                nearest = p;
            }
        }
        if (!nearest) {
            tooltip.style.display = "none";
            return;
        }
        const d = nearest.raw;
        tooltip.innerHTML = `
            <div style="font-weight:700; color:${nearest.breach ? "#f87171" : "#60a5fa"};">${Number(d.temperature).toFixed(1)}°C ${nearest.breach ? "(BREACH)" : "(OK)"}</div>
            <div>Humidity: ${Number(d.humidity).toFixed(1)}%</div>
            <div>RFID: <strong>${escapeHtml(d.rfidUid || "—")}</strong></div>
            <div>${formatDateTime(d.timestamp)}</div>
        `;
        tooltip.style.display = "block";
        const left = nearest.x + 14 + 175 > rect.width ? nearest.x - 180 : nearest.x + 14;
        const top = Math.max(8, nearest.y - 45);
        tooltip.style.left = `${left}px`;
        tooltip.style.top = `${top}px`;
    });

    canvas.addEventListener("mouseleave", () => {
        tooltip.style.display = "none";
    });

    window.addEventListener("resize", () => {
        if (activeTab === "live-temp") {
            drawLiveChart(rollingHistory);
        }
    });
}

/* ==========================================================================
   RFID Lookup & Temperature Breach History View
   ========================================================================== */
async function inspectRfid(uid, switchToTab = true) {
    const clean = (uid || "").trim();
    if (!clean) return;
    inspectedRfidUid = clean;

    const input = document.getElementById("lookup-rfid-input");
    if (input) input.value = clean;
    if (switchToTab) switchTab("rfid-lookup");

    await fetchRfidSummaryQuietly(clean);
}

function lookupLatestScannedTag() {
    inspectRfid(latestRfidUid || PHARMA_CONFIG.primaryRfid, true);
}

async function fetchRfidSummaryQuietly(uid, signal) {
    try {
        const res = await fetchWithTimeout(apiUrl(`/api/rfid/${encodeURIComponent(uid)}/summary`), POLL_TIMEOUT_MS, signal);
        if (!res.ok) {
            throw new Error(`HTTP ${res.status}`);
        }
        renderRfidSummary(await res.json());
    } catch (err) {
        if (err && err.name === "AbortError") return;
        console.error("Failed to fetch RFID summary:", err);
    }
}

function renderRfidSummary(s) {
    if (!s) return;
    const status = (s.validityStatus || "INVALID").toUpperCase();
    const hero = document.getElementById("rfid-validity-hero");
    const heroUid = document.getElementById("rfid-hero-uid");
    const heroLabel = document.getElementById("rfid-hero-label");
    const badge = document.getElementById("rfid-validity-badge");

    if (hero) {
        hero.className = "validity-hero";
        hero.classList.add(status === "VALID" ? "valid" : status === "TAMPER" ? "tamper" : "invalid");
    }
    if (heroUid) heroUid.textContent = s.rfidUid || "—";
    if (heroLabel) heroLabel.textContent = s.label || "";
    if (badge) {
        badge.textContent = status === "VALID" ? "✓ VALID" : status === "TAMPER" ? "🚨 TAMPER" : "⚠ INVALID";
    }

    setText("rfid-ledger-status-badge", s.ledgerStatus || "EVM_STANDBY_OFFLINE");
    setText("rfid-batch-id", s.batchId || "—");
    setText("rfid-current-hub", s.currentHub || "—");
    setText("rfid-scan-count", String(s.scanCount ?? 0));
    setText("rfid-last-seen", s.lastSeen ? formatDateTime(s.lastSeen) : "Never scanned");
    setText("rfid-last-env", s.lastTemperature != null ? `${Number(s.lastTemperature).toFixed(1)}°C / ${Number(s.lastHumidity ?? 0).toFixed(1)}%` : "—");
    setText("rfid-evm-version", s.evmVersion || "—");
    setText("rfid-latest-txhash", s.latestTxHash || "No ledger hash recorded yet");

    if (s.thresholdMin != null && s.thresholdMax != null) {
        setText("rfid-threshold-badge", `${Number(s.thresholdMin).toFixed(1)}°C – ${Number(s.thresholdMax).toFixed(1)}°C`);
    }

    const bCount = s.breachCount ?? 0;
    setText("rfid-breach-count", String(bCount));
    setText("rfid-breach-duration", s.totalBreachFormatted || formatDuration(s.totalBreachSeconds || 0));
    setText("rfid-breach-seconds", `${s.totalBreachSeconds ?? 0} seconds total`);
    setText("rfid-intervals-badge", String((s.breachIntervals || []).length));

    const bCountBox = document.getElementById("rfid-breach-count-box");
    const bDurBox = document.getElementById("rfid-breach-dur-box");
    const bActiveBox = document.getElementById("rfid-breach-active-box");
    const bActiveVal = document.getElementById("rfid-breach-active");

    if (bCountBox) bCountBox.classList.toggle("alert", bCount > 0);
    if (bDurBox) bDurBox.classList.toggle("alert", (s.totalBreachSeconds ?? 0) > 0);
    if (bActiveBox) bActiveBox.classList.toggle("alert", Boolean(s.activeBreach));
    if (bActiveVal) {
        bActiveVal.textContent = s.activeBreach ? "ACTIVE BREACH" : "SAFE";
        bActiveVal.className = `kpi-metric ${s.activeBreach ? "breach" : "ok"}`;
        bActiveVal.style.fontSize = "1.05rem";
    }

    // Breach windows table
    const btbody = document.getElementById("rfid-breaches-tbody");
    const intervals = Array.isArray(s.breachIntervals) ? s.breachIntervals : [];
    if (btbody) {
        if (intervals.length === 0) {
            btbody.innerHTML = `<tr><td colspan="9" style="text-align:center; color:#94a3b8; padding:1.5rem;">No temperature breaches recorded for ${escapeHtml(s.rfidUid || "this tag")}.</td></tr>`;
        } else {
            btbody.innerHTML = intervals.map(b => {
                const truncated = b.txHash && b.txHash.length > 20
                    ? `${b.txHash.substring(0, 10)}...${b.txHash.substring(b.txHash.length - 6)}`
                    : (b.txHash || "—");
                return `
                    <tr>
                        <td style="white-space:nowrap; font-size:0.78rem;">${formatDateTime(b.startTime)}</td>
                        <td style="white-space:nowrap; font-size:0.78rem;">${b.active ? `<span class="badge badge-danger">Ongoing</span>` : formatDateTime(b.endTime)}</td>
                        <td style="font-weight:700; white-space:nowrap;">${escapeHtml(b.durationFormatted || formatDuration(b.durationSeconds))} <span style="color:#64748b; font-size:0.72rem;">(${b.durationSeconds}s)</span></td>
                        <td style="font-weight:700; color:#dc2626;">${Number(b.peakTemperature).toFixed(1)}°C</td>
                        <td style="font-size:0.78rem; white-space:nowrap;">${Number(b.minRecordedTemperature).toFixed(1)}°C / ${Number(b.maxRecordedTemperature).toFixed(1)}°C</td>
                        <td style="font-size:0.76rem; white-space:nowrap;">${Number(b.thresholdMin).toFixed(1)}–${Number(b.thresholdMax).toFixed(1)}°C</td>
                        <td>${b.readingCount}</td>
                        <td>${escapeHtml(b.locationName || "—")}</td>
                        <td class="mono-cell" style="color:#0284c7;" title="${escapeHtml(b.txHash || "")}">${escapeHtml(truncated)}</td>
                    </tr>
                `;
            }).join("");
        }
    }

    // Tag-specific recent ledger entries
    const ltbody = document.getElementById("rfid-ledger-tbody");
    const entries = Array.isArray(s.recentLedgerEntries) ? s.recentLedgerEntries : [];
    if (ltbody) {
        if (entries.length === 0) {
            ltbody.innerHTML = `<tr><td colspan="6" style="text-align:center; color:#94a3b8; padding:1.5rem;">No ledger entries recorded for ${escapeHtml(s.rfidUid || "this tag")}.</td></tr>`;
        } else {
            ltbody.innerHTML = entries.map(e => {
                const truncated = e.txHash && e.txHash.length > 20
                    ? `${e.txHash.substring(0, 10)}...${e.txHash.substring(e.txHash.length - 8)}`
                    : (e.txHash || "—");
                return `
                    <tr>
                        <td style="white-space:nowrap; font-size:0.78rem;">${formatDateTime(e.timestamp)}</td>
                        <td>${escapeHtml(e.locationName || "—")}</td>
                        <td style="white-space:nowrap;">${Number(e.temperature).toFixed(1)}°C / ${Number(e.humidity).toFixed(1)}%</td>
                        <td>${validityBadgeHtml(e.rfidValidity)}</td>
                        <td>${e.buzzerActive ? `<span class="badge badge-danger">Buzzer ON | ${escapeHtml(e.ledColor || "RED")}</span>` : `<span class="badge badge-success">Buzzer OFF | ${escapeHtml(e.ledColor || "GREEN")}</span>`}</td>
                        <td class="mono-cell" style="color:#0284c7; white-space:nowrap;" title="${escapeHtml(e.txHash || "")}">
                            ${escapeHtml(truncated)}
                            <button class="copy-btn" onclick="copyToClipboard('${escapeAttr(e.txHash || "")}', this)" style="margin-left:0.25rem;">Copy</button>
                        </td>
                    </tr>
                `;
            }).join("");
        }
    }
}

/* ==========================================================================
   Simulation Rig & Forms
   ========================================================================== */
function setupEventHandlers() {
    const customForm = document.getElementById("custom-telemetry-form");
    if (customForm) {
        customForm.addEventListener("submit", async e => {
            e.preventDefault();
            await sendTelemetryPayload({
                rfidUid: document.getElementById("form-rfid-uid").value.trim(),
                batchId: document.getElementById("form-batch-id").value.trim(),
                temperature: parseFloat(document.getElementById("form-temperature").value),
                humidity: parseFloat(document.getElementById("form-humidity").value),
                locationName: document.getElementById("form-location-name").value
            });
        });
    }

    const lookupForm = document.getElementById("rfid-lookup-form");
    if (lookupForm) {
        lookupForm.addEventListener("submit", e => {
            e.preventDefault();
            const uid = document.getElementById("lookup-rfid-input").value.trim();
            if (uid) inspectRfid(uid, false);
        });
    }
}

async function sendTelemetryPayload(payload) {
    try {
        const response = await fetch(apiUrl("/api/telemetry"), {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload)
        });
        if (!response.ok) {
            const err = await response.text();
            showToast(`Ingestion error (HTTP ${response.status}): ${err}`, "danger");
            return;
        }
        const data = await response.json();
        showFeedbackModal(data);
        if (data.rfidUid) {
            latestRfidUid = data.rfidUid;
            inspectedRfidUid = data.rfidUid;
        }
        await pollOnce(true);
    } catch (err) {
        console.error("Telemetry ingestion error:", err);
        showToast("Network error contacting hosted telemetry API.", "danger");
    }
}

function simulateAuthorizedScan(rfidUid, hubName, temp, humidity) {
    const batchId = document.getElementById("batch-id-val")?.textContent?.trim() || PHARMA_CONFIG.defaultBatchId;
    return sendTelemetryPayload({ rfidUid, batchId, temperature: temp, humidity, locationName: hubName });
}

function simulateUnauthorizedScan() {
    const batchId = document.getElementById("batch-id-val")?.textContent?.trim() || PHARMA_CONFIG.defaultBatchId;
    return sendTelemetryPayload({
        rfidUid: "DEADBEEF",
        batchId,
        temperature: 4.8,
        humidity: 48.0,
        locationName: "Distributor Hub (College)"
    });
}

function simulateThermalExcursion() {
    const batchId = document.getElementById("batch-id-val")?.textContent?.trim() || PHARMA_CONFIG.defaultBatchId;
    return sendTelemetryPayload({
        rfidUid: PHARMA_CONFIG.primaryRfid,
        batchId,
        temperature: Math.max(11.4, PHARMA_CONFIG.tempMax + 3.4),
        humidity: 62.0,
        locationName: "Distributor Hub (College)"
    });
}

async function resetBatchCustody() {
    const batchId = document.getElementById("batch-id-val")?.textContent?.trim() || PHARMA_CONFIG.defaultBatchId;
    try {
        const res = await fetch(apiUrl(`/api/batch/reset?batchId=${encodeURIComponent(batchId)}`), { method: "POST" });
        if (res.ok) {
            showToast("Batch custody reset to Manufacturer Hub.", "success");
            await pollOnce(true);
        }
    } catch (err) {
        console.error("Reset error:", err);
    }
}

/* ==========================================================================
   UI Helpers
   ========================================================================== */
function setText(id, val) {
    const el = document.getElementById(id);
    if (el) el.textContent = val;
}

function showFeedbackModal(data) {
    const modalEl = document.getElementById("response-feedback-card");
    const jsonEl = document.getElementById("response-json-preview");
    if (modalEl && jsonEl) {
        jsonEl.textContent = JSON.stringify(data, null, 2);
        modalEl.style.display = "block";
    }
}

function hideFeedbackModal() {
    const modalEl = document.getElementById("response-feedback-card");
    if (modalEl) modalEl.style.display = "none";
}

function copyToClipboard(text, btnElement) {
    if (!text) return;
    navigator.clipboard.writeText(text).then(() => {
        const orig = btnElement ? btnElement.textContent : "";
        if (btnElement) btnElement.textContent = "Copied!";
        setTimeout(() => { if (btnElement) btnElement.textContent = orig; }, 1400);
    }).catch(err => console.error("Copy failed:", err));
}

function formatDateTime(ts) {
    if (!ts) return "—";
    return String(ts).replace("T", " ").substring(0, 19);
}

function formatDuration(totalSec) {
    const s = Math.max(0, Math.floor(Number(totalSec) || 0));
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const sec = s % 60;
    if (h > 0) return `${h}h ${String(m).padStart(2, "0")}m ${String(sec).padStart(2, "0")}s`;
    if (m > 0) return `${m}m ${String(sec).padStart(2, "0")}s`;
    return `${sec}s`;
}

function formatShortAge(sec) {
    if (sec < 60) return `${sec}s`;
    if (sec < 3600) return `${Math.floor(sec / 60)}m ${sec % 60}s`;
    return `${Math.floor(sec / 3600)}h ${Math.floor((sec % 3600) / 60)}m`;
}

function showToast(message, type = "success") {
    const toast = document.createElement("div");
    toast.style.cssText = `position:fixed;bottom:20px;right:20px;background:${type === "danger" ? "#ef4444" : "#10b981"};color:#fff;padding:0.75rem 1.25rem;border-radius:6px;box-shadow:0 4px 6px -1px rgb(0 0 0 / 0.15);z-index:9999;font-size:0.84rem;font-weight:600;max-width:360px;`;
    toast.textContent = message;
    document.body.appendChild(toast);
    setTimeout(() => {
        toast.style.opacity = "0";
        toast.style.transition = "opacity 0.4s ease";
        setTimeout(() => toast.remove(), 400);
    }, 3000);
}

function escapeHtml(str) {
    return String(str ?? "")
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#039;");
}

function escapeAttr(str) {
    return escapeHtml(str).replace(/\\/g, "\\\\");
}
