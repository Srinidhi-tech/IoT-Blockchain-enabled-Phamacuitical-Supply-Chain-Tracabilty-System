/**
 * PharmaTrace ESP32 Hosted Cold-Chain Telemetry Node (Arduino / PlatformIO)
 *
 * Hardware:
 *   - ESP32 DevKit v1 (3.3V logic ONLY — do NOT feed 5V into MFRC522!)
 *   - MFRC522 13.56 MHz RFID Reader (SPI)
 *   - DHT22 (AM2302) Temperature & Humidity Sensor
 *   - Active Piezo Buzzer + Red Alarm LED + Green Status LED
 *
 * Key Features:
 *   1. Hosted HTTPS ingestion (no local Mac/LAN IP) via WiFiClientSecure + TLS.
 *   2. Non-blocking Wi-Fi auto-reconnect (never traps loop() or starves RFID reads).
 *   3. Exact 8-char uppercase hex RFID UID formatting (e.g. "2AF52B07" / "659A1707")
 *      with immediate POST to /api/telemetry and full error diagnostics on failure.
 *   4. Non-blocking 2000ms DHT22 temperature loop checking MIN_TEMP / MAX_TEMP,
 *      driving buzzer + red LED via millis() state machine, and tracking local
 *      breach count & elapsed duration even when offline.
 *
 * Hardware & Pin Caveats:
 *   - GPIO 2 (GREEN_LED_PIN): ESP32 strapping pin wired to the onboard blue LED on
 *     most DevKit boards (active HIGH). External loads pulling GPIO 2 HIGH during
 *     boot can prevent flashing/booting. Safe alternative: GPIO 25, 26, 27, 32, or 33.
 *   - GPIO 15 (RED_LED_PIN): Strapping pin (outputs PWM briefly at boot; pulling it
 *     HIGH silences ROM boot logs). Safe alternative: GPIO 26 or 27.
 *   - GPIO 4 (DHT_PIN): Use a 4.7k-10k ohm pull-up resistor between DATA and 3.3V
 *     if using a bare 4-pin DHT22 sensor. DHT22 hardware needs ~2s between reads.
 *   - Blocking Delay Caveat: Do NOT use delay() inside buzzer alarm loops (e.g.
 *     for (...) { digitalWrite(...); delay(200); }) or confirmation flashes. Blocking
 *     delays starve MFRC522 card detection and skew the 2-second DHT22 timer.
 *     This sketch uses a pure millis()-driven actuator state machine instead.
 *   - TLS Latency Caveat: WiFiClientSecure TLS handshakes on ESP32 can take
 *     300ms-1500ms. Keep timeouts bounded and apply backoff when the server is down
 *     so offline retries never stall local temperature alarms or RFID scans.
 *   - Serial Monitor Baud: 115200.
 */

#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <ArduinoJson.h>
#include <SPI.h>
#include <MFRC522.h>
#include <DHT.h>

// ======================= Network & Hosted API =======================
const char* WIFI_SSID     = "YOUR_WIFI_SSID";
const char* WIFI_PASSWORD = "YOUR_WIFI_PASSWORD";

// Hosted HTTPS endpoint (replace with your deployed backend URL — NO local Mac/LAN IP)
const char* SERVER_URL    = "https://your-pharmatrace-backend.example.com/api/telemetry";

// Set to 1 ONLY for temporary bench testing if you have not yet pasted your host's Root CA.
// Production deployments MUST keep this 0 and supply ROOT_CA_CERT below.
#define USE_INSECURE_TLS 0

#if !USE_INSECURE_TLS
// Paste the PEM Root CA certificate trusted by your HTTPS host
// (e.g. ISRG Root X1 for Let's Encrypt / Render / Railway / Fly / Cloudflare).
const char* ROOT_CA_CERT = R"EOF(
-----BEGIN CERTIFICATE-----
REPLACE_WITH_YOUR_HOST_ROOT_CA_PEM
-----END CERTIFICATE-----
)EOF";
#endif

// ======================= Batch, Node & Threshold Config =======================
const char* BATCH_ID         = "VAX-B4920-COVID19";
const char* HUB_LOCATION     = "Distributor Hub (College)";
const char* DEFAULT_NODE_UID = "2AF52B07"; // Authorized tag UID used for 2s live temp heartbeats

// Configurable cold-chain thresholds (°C) — match backend MIN_TEMP / MAX_TEMP
const float MIN_TEMP = 2.0f;
const float MAX_TEMP = 8.0f;

// Timing intervals (non-blocking millis())
const unsigned long TEMP_CHECK_INTERVAL_MS   = 2000UL;  // 2-second DHT22 check & sync target
const unsigned long SCAN_COOLDOWN_MS         = 2500UL;  // RFID duplicate tap debounce
const unsigned long WIFI_RETRY_INTERVAL_MS   = 10000UL; // Auto-reconnect check cadence
const unsigned long MAX_SYNC_BACKOFF_MS      = 15000UL; // Cap retry delay when backend unreachable
const unsigned long HTTP_TIMEOUT_MS          = 5000UL;  // Keep TLS calls bounded
const unsigned long GREEN_CONFIRM_MS         = 800UL;   // Valid scan LED hold duration
const unsigned long BUZZER_PULSE_ON_MS       = 200UL;   // Alarm chirp ON duration
const unsigned long BUZZER_PULSE_OFF_MS      = 150UL;   // Alarm chirp OFF duration

// Set to 1 only if testing ESP32 without a physical DHT22 attached
#define SIMULATE_DHT_IF_MISSING 0

// ======================= Pin Assignments =======================
// ESP32 default hardware VSPI pins: MOSI=GPIO 23, MISO=GPIO 19, SCK=GPIO 18
#define SS_PIN         5    // MFRC522 SDA / SS
#define RST_PIN        22   // MFRC522 RST
#define DHT_PIN        4    // DHT22 Data pin (needs 4.7k-10k pull-up to 3.3V if bare sensor)
#define DHT_TYPE       DHT22
#define BUZZER_PIN     13   // Active buzzer (+)
#define RED_LED_PIN    15   // Alarm LED (+) — strapping pin note above
#define GREEN_LED_PIN  2    // Status LED (+) — strapping / onboard LED note above

// ======================= Instances & State =======================
MFRC522 mfrc522(SS_PIN, RST_PIN);
DHT dht(DHT_PIN, DHT_TYPE);
WiFiClientSecure secureClient;

// Timers
unsigned long lastTempCheckMs      = 0;
unsigned long lastRfidScanMs       = 0;
unsigned long lastWifiAttemptMs    = 0;
unsigned long lastSyncAttemptMs    = 0;
unsigned long syncBackoffMs        = TEMP_CHECK_INTERVAL_MS;

// Latest sensor & identity state
float lastTempC                    = NAN;
float lastHumidity                 = NAN;
String activeHeartbeatUid          = DEFAULT_NODE_UID;

// Local breach tracking (authoritative when offline; reconciled with backend on HTTP 200)
bool localBreachActive             = false;
unsigned long localBreachCount     = 0;
unsigned long localBreachStartMs   = 0;
unsigned long localClosedBreachSec = 0;
float localPeakTempC               = NAN;

// Backend alert flag (e.g. unauthorized RFID tamper triggers temporary buzzer/LED alarm)
bool tamperAlarmActive             = false;
unsigned long tamperAlarmUntilMs   = 0;
const unsigned long TAMPER_ALARM_DURATION_MS = 2500UL;

// Non-blocking actuator state machine
bool greenConfirmActive            = false;
unsigned long greenConfirmUntilMs  = 0;
bool buzzerPinState                = false;
unsigned long lastBuzzerToggleMs   = 0;

// ======================= Helper Declarations =======================
String formatRfidUid(const byte* buffer, byte bufferSize);
void maintainWiFi();
void checkTemperatureAndSync();
void handleRfidScan();
void updateLocalBreachState(float tempC);
unsigned long getLocalTotalBreachSeconds();
bool sendTelemetry(const String& rfidUid, float tempC, float humidity, bool isRfidTap);
void updateActuators();
void printFormattedDuration(unsigned long totalSec);

void setup() {
  Serial.begin(115200);
  delay(200);
  Serial.println("\n[PharmaTrace] Booting ESP32 Hosted Cold-Chain Node...");
  Serial.printf("[Config] Endpoint: %s\n", SERVER_URL);
  Serial.printf("[Config] Thresholds: %.1f C to %.1f C | Loop: %lu ms\n",
                MIN_TEMP, MAX_TEMP, TEMP_CHECK_INTERVAL_MS);

  pinMode(BUZZER_PIN, OUTPUT);
  pinMode(RED_LED_PIN, OUTPUT);
  pinMode(GREEN_LED_PIN, OUTPUT);
  digitalWrite(BUZZER_PIN, LOW);
  digitalWrite(RED_LED_PIN, LOW);
  digitalWrite(GREEN_LED_PIN, LOW);

  // Configure TLS client once
#if USE_INSECURE_TLS
  Serial.println("[TLS WARNING] USE_INSECURE_TLS=1 (certificate verification disabled — bench testing ONLY!).");
  secureClient.setInsecure();
#else
  secureClient.setCACert(ROOT_CA_CERT);
#endif
  secureClient.setHandshakeTimeout(5);

  // Initialize SPI & MFRC522 (3.3V)
  SPI.begin();
  mfrc522.PCD_Init();
  delay(50);
  Serial.print("[RFID] ");
  mfrc522.PCD_DumpVersionToSerial();

  // Initialize DHT22
  dht.begin();

  // Enable Wi-Fi auto-reconnect and kick off initial connection (non-blocking)
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.persistent(false);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  lastWifiAttemptMs = millis();

  // Schedule first DHT22 check immediately after stabilization (2000ms)
  lastTempCheckMs = millis();
  Serial.println("[PharmaTrace] Ready. Monitoring DHT22 every 2s & listening for RFID scans...");
}

void loop() {
  // 1. Keep Wi-Fi connected without blocking RFID or temperature checks
  maintainWiFi();

  // 2. Always check RFID reader first so card taps stay ultra-responsive
  handleRfidScan();

  // 3. Non-blocking 2-second DHT22 temperature check & hosted sync
  checkTemperatureAndSync();

  // 4. Non-blocking buzzer / LED state machine
  updateActuators();
}

void maintainWiFi() {
  if (WiFi.status() == WL_CONNECTED) {
    return;
  }
  unsigned long now = millis();
  if (now - lastWifiAttemptMs >= WIFI_RETRY_INTERVAL_MS) {
    lastWifiAttemptMs = now;
    Serial.printf("[Wi-Fi] Disconnected (status=%d). Reconnecting to %s...\n",
                  WiFi.status(), WIFI_SSID);
    WiFi.disconnect(false, false);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  }
}

void handleRfidScan() {
  if (!mfrc522.PICC_IsNewCardPresent() || !mfrc522.PICC_ReadCardSerial()) {
    return;
  }

  unsigned long now = millis();
  if (now - lastRfidScanMs < SCAN_COOLDOWN_MS) {
    mfrc522.PICC_HaltA();
    mfrc522.PCD_StopCrypto1();
    return;
  }
  lastRfidScanMs = now;

  String rfidUid = formatRfidUid(mfrc522.uid.uidByte, mfrc522.uid.size);
  Serial.println("\n========================================");
  Serial.printf("[RFID TAP] UID: %s\n", rfidUid.c_str());

  // Use the latest valid DHT22 reading (read directly if none cached yet)
  float tempToSend = lastTempC;
  float humToSend  = lastHumidity;
  if (isnan(tempToSend) || isnan(humToSend)) {
    tempToSend = dht.readTemperature();
    humToSend  = dht.readHumidity();
    if (!isnan(tempToSend) && !isnan(humToSend)) {
      lastTempC    = tempToSend;
      lastHumidity = humToSend;
      updateLocalBreachState(tempToSend);
    } else {
      Serial.println("[DHT22] No valid sensor reading yet; sending 0.0 placeholder flagged in Serial.");
      tempToSend = 0.0f;
      humToSend  = 0.0f;
    }
  }

  // Always attempt immediate POST on physical RFID scan
  syncBackoffMs = TEMP_CHECK_INTERVAL_MS;
  sendTelemetry(rfidUid, tempToSend, humToSend, true);

  mfrc522.PICC_HaltA();
  mfrc522.PCD_StopCrypto1();
}

void checkTemperatureAndSync() {
  unsigned long now = millis();
  if (now - lastTempCheckMs < TEMP_CHECK_INTERVAL_MS) {
    return;
  }
  lastTempCheckMs = now;

  float tempC    = dht.readTemperature();
  float humidity = dht.readHumidity();

  if (isnan(tempC) || isnan(humidity)) {
#if SIMULATE_DHT_IF_MISSING
    tempC    = 4.5f;
    humidity = 45.0f;
    Serial.println("[DHT22 SIM] Sensor missing; using simulated 4.5 C / 45.0%.");
#else
    Serial.println("[DHT22 ERROR] Failed to read from sensor (check wiring & pull-up resistor).");
    return;
#endif
  }

  lastTempC    = tempC;
  lastHumidity = humidity;

  // Evaluate thresholds locally immediately (works 100% offline)
  updateLocalBreachState(tempC);

  Serial.printf("[DHT22 2s] Temp: %.1f C | Hum: %.1f %% | Range: %.1f..%.1f C | LocalBreaches: %lu | TotalDur: ",
                tempC, humidity, MIN_TEMP, MAX_TEMP, localBreachCount);
  printFormattedDuration(getLocalTotalBreachSeconds());
  Serial.printf(" | Active: %s\n", localBreachActive ? "YES" : "NO");

  // Sync to hosted backend respecting retry backoff so offline state never starves RFID reads
  if (WiFi.status() == WL_CONNECTED && (now - lastSyncAttemptMs >= syncBackoffMs)) {
    lastSyncAttemptMs = now;
    bool ok = sendTelemetry(activeHeartbeatUid, tempC, humidity, false);
    if (ok) {
      syncBackoffMs = TEMP_CHECK_INTERVAL_MS;
    } else {
      syncBackoffMs = min(syncBackoffMs * 2UL, MAX_SYNC_BACKOFF_MS);
      Serial.printf("[Sync] Backing off next auto-POST to %lu ms (local alarm stays active).\n",
                    syncBackoffMs);
    }
  } else if (WiFi.status() != WL_CONNECTED) {
    Serial.println("[Sync] Offline — tracking breach state locally until Wi-Fi reconnects.");
  }
}

void updateLocalBreachState(float tempC) {
  bool outOfThreshold = (tempC < MIN_TEMP || tempC > MAX_TEMP);
  unsigned long now = millis();

  if (outOfThreshold) {
    if (!localBreachActive) {
      localBreachActive  = true;
      localBreachStartMs = now;
      localBreachCount++;
      localPeakTempC     = tempC;
      Serial.printf("[LOCAL BREACH START] #%lu Temp %.1f C outside [%.1f, %.1f] C!\n",
                    localBreachCount, tempC, MIN_TEMP, MAX_TEMP);
    } else {
      float currDev = tempC > MAX_TEMP ? (tempC - MAX_TEMP) : (MIN_TEMP - tempC);
      float peakDev = localPeakTempC > MAX_TEMP ? (localPeakTempC - MAX_TEMP) : (MIN_TEMP - localPeakTempC);
      if (currDev >= peakDev) {
        localPeakTempC = tempC;
      }
    }
  } else if (localBreachActive) {
    unsigned long elapsedSec = (now - localBreachStartMs) / 1000UL;
    localClosedBreachSec += elapsedSec;
    localBreachActive = false;
    Serial.printf("[LOCAL BREACH ENDED] Returned to %.1f C. Window: %lu s | Peak: %.1f C\n",
                  tempC, elapsedSec, localPeakTempC);
  }
}

unsigned long getLocalTotalBreachSeconds() {
  if (!localBreachActive) {
    return localClosedBreachSec;
  }
  return localClosedBreachSec + ((millis() - localBreachStartMs) / 1000UL);
}

/**
 * Formats raw MFRC522 UID bytes into uppercase hex without spaces.
 * Example: {0x2A, 0xF5, 0x2B, 0x07} -> "2AF52B07"
 */
String formatRfidUid(const byte* buffer, byte bufferSize) {
  String uidString;
  uidString.reserve(bufferSize * 2);
  for (byte i = 0; i < bufferSize; i++) {
    char hexByte[3];
    sprintf(hexByte, "%02X", buffer[i]);
    uidString += hexByte;
  }
  uidString.toUpperCase();
  return uidString;
}

/**
 * POSTs telemetry JSON to the hosted HTTPS backend.
 * On non-200 HTTP code or JSON parse error, logs HTTP code, error string, and raw body.
 */
bool sendTelemetry(const String& rfidUid, float tempC, float humidity, bool isRfidTap) {
  if (WiFi.status() != WL_CONNECTED) {
    Serial.println("[HTTP] Skipped POST: Wi-Fi not connected.");
    return false;
  }

  HTTPClient http;
  http.setConnectTimeout(HTTP_TIMEOUT_MS);
  http.setTimeout(HTTP_TIMEOUT_MS);

  if (!http.begin(secureClient, SERVER_URL)) {
    Serial.printf("[HTTP ERROR] http.begin() failed for URL: %s\n", SERVER_URL);
    return false;
  }
  http.addHeader("Content-Type", "application/json");

#if ARDUINOJSON_VERSION_MAJOR >= 7
  JsonDocument doc;
#else
  StaticJsonDocument<256> doc;
#endif
  doc["rfidUid"]      = rfidUid;
  doc["batchId"]      = BATCH_ID;
  doc["temperature"]  = serialized(String(tempC, 2));
  doc["humidity"]     = serialized(String(humidity, 2));
  doc["locationName"] = HUB_LOCATION;

  String requestBody;
  serializeJson(doc, requestBody);

  Serial.printf("[HTTP POST] (%s) %s -> %s\n",
                isRfidTap ? "RFID" : "2s-LIVE", SERVER_URL, requestBody.c_str());

  int httpCode = http.POST(requestBody);
  String rawBody = http.getString();

  if (httpCode != HTTP_CODE_OK) {
    Serial.printf("[HTTP ERROR] Code: %d | Error: %s\n",
                  httpCode, http.errorToString(httpCode).c_str());
    Serial.printf("[HTTP ERROR] Raw Body: %s\n",
                  rawBody.length() > 0 ? rawBody.c_str() : "<empty>");
    http.end();
    return false;
  }

#if ARDUINOJSON_VERSION_MAJOR >= 7
  JsonDocument resDoc;
#else
  StaticJsonDocument<1024> resDoc;
#endif
  DeserializationError jsonErr = deserializeJson(resDoc, rawBody);
  if (jsonErr) {
    Serial.printf("[JSON ERROR] HTTP %d | Parse failed: %s\n", httpCode, jsonErr.c_str());
    Serial.printf("[JSON ERROR] Raw Body: %s\n",
                  rawBody.length() > 0 ? rawBody.c_str() : "<empty>");
    http.end();
    return false;
  }

  bool isValidTag          = resDoc["valid"] | false;
  bool buzzerDirective     = resDoc["buzzer"] | false;
  bool activeBreach        = resDoc["activeBreach"] | false;
  long serverBreachCount   = resDoc["breachCount"] | 0L;
  long serverBreachSeconds = resDoc["totalBreachSeconds"] | 0L;
  const char* status       = resDoc["verificationStatus"] | "UNKNOWN";
  const char* ledColor     = resDoc["led"] | "GREEN";
  const char* message      = resDoc["message"] | "";

  Serial.printf("[API 200] Status=%s | Valid=%s | Buzzer=%s | LED=%s | Breaches=%ld | TotalSec=%ld | Active=%s\n",
                status,
                isValidTag ? "YES" : "NO",
                buzzerDirective ? "ON" : "OFF",
                ledColor,
                serverBreachCount,
                serverBreachSeconds,
                activeBreach ? "YES" : "NO");
  if (message[0] != '\0') {
    Serial.printf("[API MSG] %s\n", message);
  }

  if (isRfidTap) {
    if (isValidTag) {
      // Remember valid tag for subsequent 2-second live temperature heartbeats
      activeHeartbeatUid = rfidUid;
      if (!localBreachActive && !buzzerDirective) {
        greenConfirmActive  = true;
        greenConfirmUntilMs = millis() + GREEN_CONFIRM_MS;
      }
    } else {
      // Unauthorized / tamper tag tap triggers non-blocking alarm window
      tamperAlarmActive  = true;
      tamperAlarmUntilMs = millis() + TAMPER_ALARM_DURATION_MS;
      greenConfirmActive = false;
    }
  } else if (buzzerDirective && !localBreachActive) {
    // Server threshold differs from local sketch constants — honor backend buzzer flag
    tamperAlarmActive  = true;
    tamperAlarmUntilMs = millis() + TEMP_CHECK_INTERVAL_MS;
  }

  http.end();
  return true;
}

/**
 * Pure non-blocking millis() state machine for Buzzer, Red LED, and Green LED.
 * Never calls delay(), keeping RFID detection and DHT22 timing sharp.
 */
void updateActuators() {
  unsigned long now = millis();

  if (tamperAlarmActive && (long)(now - tamperAlarmUntilMs) >= 0) {
    tamperAlarmActive = false;
  }
  if (greenConfirmActive && (long)(now - greenConfirmUntilMs) >= 0) {
    greenConfirmActive = false;
  }

  bool alarmOn = localBreachActive || tamperAlarmActive;

  if (alarmOn) {
    digitalWrite(GREEN_LED_PIN, LOW);
    digitalWrite(RED_LED_PIN, HIGH);

    unsigned long phaseDuration = buzzerPinState ? BUZZER_PULSE_ON_MS : BUZZER_PULSE_OFF_MS;
    if (now - lastBuzzerToggleMs >= phaseDuration) {
      lastBuzzerToggleMs = now;
      buzzerPinState = !buzzerPinState;
      digitalWrite(BUZZER_PIN, buzzerPinState ? HIGH : LOW);
    }
  } else {
    buzzerPinState = false;
    digitalWrite(BUZZER_PIN, LOW);
    digitalWrite(RED_LED_PIN, LOW);
    digitalWrite(GREEN_LED_PIN, greenConfirmActive ? HIGH : LOW);
  }
}

void printFormattedDuration(unsigned long totalSec) {
  unsigned long h = totalSec / 3600UL;
  unsigned long m = (totalSec % 3600UL) / 60UL;
  unsigned long s = totalSec % 60UL;
  if (h > 0) {
    Serial.printf("%luh %02lum %02lus", h, m, s);
  } else if (m > 0) {
    Serial.printf("%lum %02lus", m, s);
  } else {
    Serial.printf("%lus", s);
  }
}
