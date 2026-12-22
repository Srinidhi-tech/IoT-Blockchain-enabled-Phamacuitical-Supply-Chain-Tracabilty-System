# PharmaTrace Enterprise Cold-Chain Platform

> **Hosted Spring Boot + Thymeleaf + ESP32 Platform for 2-Second Live Temperature Monitoring, Threshold Buzzer Alerts, Strict RFID Authorization (`VALID` / `INVALID` / `TAMPER`), Breach Interval History, and Keccak-256 Ledger Notarization**

No local Mac IP or LAN routing is required. The backend, dashboard, and ESP32 firmware all use a single hosted HTTPS base URL configured via environment variables.

---

## Hosted Configuration (Environment Variables)

See [`.env.example`](.env.example) for a complete template:

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `PORT` | `8080` | Server HTTP port (auto-injected by Render, Railway, Fly.io, Cloud Run) |
| `SPRING_DATASOURCE_URL` | `jdbc:h2:file:./data/coldchaindb;...` | Persistent H2 database file or hosted JDBC URL |
| `PHARMATRACE_API_BASE_URL` | *(empty = same-origin)* | Hosted HTTPS API base URL when dashboard is hosted separately |
| `VITE_API_BASE_URL` | *(example in `.env.example`)* | For separate Vite/static frontend deployments |
| `CORS_ALLOWED_ORIGINS` | `*` | Comma-separated origins/patterns (e.g. `https://pharmatrace.vercel.app`) |
| `PHARMATRACE_AUTHORIZED_UIDS` | `2AF52B07,659A1707` | Strict whitelist of authorized RFID tag UIDs |
| `PHARMATRACE_TAMPER_UIDS` | *(empty)* | Optional explicit tamper/blacklist UIDs |
| `MIN_TEMP` / `MAX_TEMP` | `2.0` / `8.0` | Cold-chain threshold bounds (°C) |
| `POLL_INTERVAL_MS` | `2000` | Live Temperature dashboard polling interval |
| `TELEMETRY_STALE_SECONDS` | `8` | Age threshold for `LIVE` vs `STALE` status pill |
| `BLOCKCHAIN_RPC_URL` | *(empty)* | Optional EVM RPC endpoint; blank uses offline Keccak-256 EVM Standby |
| `H2_CONSOLE_ENABLED` | `true` | Set `false` on public production deployments |

---

## REST API Endpoints

### `POST /api/telemetry`
Accepts:
```json
{
  "rfidUid": "2AF52B07",
  "batchId": "VAX-B4920-COVID19",
  "temperature": 4.5,
  "humidity": 45.2,
  "locationName": "Distributor Hub (College)",
  "timestamp": "2026-12-22T17:00:00Z"
}
```
`timestamp` is optional (accepts ISO-8601 offset/local strings or epoch ms/seconds).

Returns:
```json
{
  "success": true,
  "valid": true,
  "rfidValidity": "VALID",
  "buzzer": false,
  "led": "GREEN",
  "verificationStatus": "AUTHENTIC_VERIFIED",
  "txHash": "0x...",
  "ledgerStatus": "EVM_STANDBY_OFFLINE",
  "rfidUid": "2AF52B07",
  "batchId": "VAX-B4920-COVID19",
  "locationName": "Distributor Hub (College)",
  "temperature": 4.5,
  "humidity": 45.2,
  "thresholdMin": 2.0,
  "thresholdMax": 8.0,
  "temperatureBreached": false,
  "breachCount": 0,
  "totalBreachSeconds": 0,
  "totalBreachFormatted": "0s",
  "activeBreach": false,
  "message": "VALID RFID VERIFIED: ...",
  "timestamp": "2026-12-22T22:30:00",
  "timestampEpochMs": 1797958800000
}
```

### `GET /api/telemetry/latest`
Optional `?rfidUid=` or `?batchId=` filter. Returns the latest reading enriched with `serverTimeEpochMs`, `timestampEpochMs`, `rfidValidity`, `valid`, `temperatureBreached`, `breachCount`, `totalBreachSeconds`, `activeBreach`.

### `GET /api/telemetry/history?limit=60`
Rolling history ordered newest-first (`limit` clamped `1..500`, optional `?rfidUid=` / `?batchId=` filter).

### `GET /api/rfid/{rfidUid}/summary`
Returns:
- `validityStatus` (`VALID` / `INVALID` / `TAMPER`), `valid`
- Custody & latest blockchain/ledger fields (`latestTxHash`, `ledgerStatus`, `evmConnected`, `evmVersion`, `recentLedgerEntries`)
- Temperature breach rollup (`breachCount`, `totalBreachSeconds`, `totalBreachFormatted`, `activeBreach`)
- Individual `breachIntervals` (`startTime`, `endTime`, `durationSeconds`, `durationFormatted`, `peakTemperature`, `minRecordedTemperature`, `maxRecordedTemperature`, `readingCount`, `active`, `txHash`)

### Utility & Batch Endpoints
- `GET /api/health` — Hosting liveness check
- `GET /api/config` — Active frontend runtime config (no hardcoded URLs/thresholds)
- `GET /api/telemetry/stats` — Aggregate logs, breaches, ledger status
- `GET /api/batch/active`, `POST /api/batch/reset`, `GET /api/batch/authorized-tags`

---

## Dashboard Views

1. **Overview & Audit**: Verification banner, batch/RFID card, DHT22 gauge, 3-hub stepper, Keccak-256 ledger card, simulation rig, and immutable audit table.
2. **Live Temperature (2s)**: Dedicated real-time view polling every `2000ms` with Pause/Resume, tab-visibility guard, `AbortController` overlap/timeout protection, `LIVE` / `STALE` / `DISCONNECTED` / `PAUSED` badge, HTML5 Canvas rolling chart (last 60 readings + safe band + hover tooltip), and rolling table.
3. **RFID Lookup & Breaches**: Search or tap any UID to view `VALID` / `INVALID` / `TAMPER` verdict badge, latest Keccak-256 ledger values, breach count, total duration out of threshold, and every breach window.

---

## ESP32 Firmware (`firmware/`)

- [`firmware/esp32_pharmatrace_node.ino`](firmware/esp32_pharmatrace_node.ino) — Hosted HTTPS (`WiFiClientSecure` + `ROOT_CA_CERT`), non-blocking Wi-Fi auto-reconnect, exact uppercase hex MFRC522 UID formatting, full HTTP/JSON error logging to Serial, non-blocking 2000ms DHT22 threshold check with offline breach tracking, and `millis()`-driven buzzer/LED state machine.
- [`firmware/platformio.ini`](firmware/platformio.ini) — Ready-to-build PlatformIO configuration.

### Running Locally
```bash
./mvnw test-compile
./mvnw spring-boot:run
```
