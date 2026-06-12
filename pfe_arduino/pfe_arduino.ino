#include <Arduino.h>
#include <WiFi.h>
#include <FirebaseESP32.h>
#include <time.h>

// =============================================
// CREDENTIALS
// =============================================
#define FIREBASE_HOST    "fir-pfe-a7c01-default-rtdb.europe-west1.firebasedatabase.app"
#define FIREBASE_API_KEY "AIzaSyBUiT2EUgOBuTZpsZiEnhA-4K-r4cHPRfE"
#define WIFI_SSID        "Iphone 17"
#define WIFI_PASSWORD    "meher12300"

// =============================================
// DEVICE LOCATION — must match Firebase tree
// =============================================
#define DEVICE_COMPANY "Sagemcom"
#define DEVICE_SITE    "Sagemcom_Kram"
#define DEVICE_STATION "Station_1"

String basePath = "";

// =============================================
// PINS
// =============================================
const int pHPin  = 36;
const int TDSPin = 39;

// =============================================
// CALIBRATION
// =============================================
const float PH_STEP = 3.3f / 4095.0f;

// pH:  1.67V → 7.5  =>  phValue = 3.5 * V + 1.9
// TDS: 1.37V → 550  =>  tdsValue = 401.5 * V
const float PH_SLOPE     = 3.5f;
const float PH_INTERCEPT = 1.95f;
const float TDS_SLOPE    = 401.5f;

// =============================================
// TIMING
// =============================================
unsigned long lastHistoryLogTime    = 0;
const unsigned long historyInterval = 30000;
unsigned long syncDelayMs           = 5000;

// =============================================
// OFFLINE BUFFER
// =============================================
const int BUFFER_MAX_SIZE = 100;
float offlinePHBuffer[BUFFER_MAX_SIZE];
int   offlineTDSBuffer[BUFFER_MAX_SIZE];
float offlineECBuffer[BUFFER_MAX_SIZE];
int   offlineTimeBuffer[BUFFER_MAX_SIZE];
int   bufferIndex = 0;

float ecValue  = 0.0f;
bool  signupOK = false;

FirebaseConfig firebaseConfig;
FirebaseAuth   firebaseAuth;
FirebaseData   fbdo;
FirebaseData   fbdo2;

// =============================================
// HELPERS
// =============================================
void flushADC(int pin, int times = 10) {
  for (int i = 0; i < times; i++) {
    analogRead(pin);
    delay(20);
  }
}

int averageAnalog(int pin, int samples = 50) {
  long sum = 0;
  for (int i = 0; i < samples; i++) {
    sum += analogRead(pin);
    delay(10);
  }
  return sum / samples;
}

int getTimestamp() {
  time_t now = time(nullptr);
  if (now > 100000) return (int)now;
  return (int)(millis() / 1000);
}

// =============================================
// FETCH SYNC DELAY FROM FIREBASE
// =============================================
void fetchSyncDelay() {
  if (Firebase.getInt(fbdo2, basePath + "/settings/sync_delay_seconds")) {
    int val = fbdo2.intData();
    if (val >= 5 && val <= 3600) {
      syncDelayMs = (unsigned long)val * 1000UL;
    }
  } else {
    Serial.println("[CONFIG ERROR] Could not read settings: " + fbdo2.errorReason());
  }
}

// =============================================
// SETUP
// =============================================
void setup() {
  analogReadResolution(12);
  analogSetAttenuation(ADC_11db);

  Serial.begin(115200);
  delay(3000);

  basePath = String("/water_data/") + DEVICE_COMPANY + "/" + DEVICE_SITE + "/" + DEVICE_STATION;

  Serial.println("\n========== HYDRO-DATA ESP32 BOOT ==========");
  Serial.println("[DEPLOYMENT TARGET] " + basePath);

  // --- WiFi ---
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  int attempts = 0;
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
    if (++attempts >= 40) {
      Serial.println("\n[ERROR] WiFi Timeout. Rebooting...");
      ESP.restart();
    }
  }
  Serial.println("\n[OK] WiFi Connected — IP: " + WiFi.localIP().toString());

  // --- NTP ---
  configTime(3600, 0, "pool.ntp.org");
  Serial.print("[NTP] Syncing");
  time_t now = time(nullptr);
  int ntpTries = 0;
  while (now < 100000 && ntpTries < 20) {
    delay(500);
    Serial.print(".");
    now = time(nullptr);
    ntpTries++;
  }
  Serial.println(now > 100000 ? "\n[NTP OK]" : "\n[NTP FAILED]");

  // --- Firebase + Anonymous Auth ---
  firebaseConfig.api_key      = FIREBASE_API_KEY;
  firebaseConfig.database_url = FIREBASE_HOST;

  Serial.print("[AUTH] Anonymous sign-in");
  if (Firebase.signUp(&firebaseConfig, &firebaseAuth, "", "")) {
    signupOK = true;
    Serial.println(" — OK");
  } else {
    Serial.println(" — FAILED: " + String(firebaseConfig.signer.signupError.message.c_str()));
  }

  Firebase.begin(&firebaseConfig, &firebaseAuth);
  Firebase.reconnectWiFi(true);

  fbdo.setResponseSize(4096);
  fbdo2.setResponseSize(4096);

  int fbAttempts = 0;
  while (!Firebase.ready()) {
    delay(500);
    Serial.print(".");
    if (++fbAttempts >= 15) break;
  }
  Serial.println(Firebase.ready() ? "\n[OK] Database Active!" : "\n[WARN] Token not ready");

  fetchSyncDelay();
  Serial.println("============================================\n");
}

// =============================================
// LOOP
// =============================================
void loop() {
  if (WiFi.status() == WL_CONNECTED && Firebase.ready()) {
    fetchSyncDelay();
  }

  // --- 1. READ TDS ---
  flushADC(TDSPin);
  int rawTDS = averageAnalog(TDSPin, 50);

  float voltageTDS = rawTDS * (3.3f / 4095.0f);
  float tdsValue   = TDS_SLOPE * voltageTDS;
  if (tdsValue < 0.0f) tdsValue = 0.0f;
  
  int roundedTDS = (int)tdsValue;

  ecValue= (float)roundedTDS / 0.5f; 
  
  delay(200);

  // --- 2. READ pH ---
  flushADC(pHPin, 10);
  int   rawPH     = averageAnalog(pHPin, 50);
  float voltagePH = rawPH * PH_STEP;
  float phValue   = PH_SLOPE * voltagePH + PH_INTERCEPT;
  phValue         = constrain(phValue, 0.0f, 14.0f);

  Serial.printf("[SENSOR] pH: %.2f (%.2fV) | TDS: %d ppm (%.2fV) | EC: %.1f µS/cm | Delay: %lu ms\n",
                phValue, voltagePH, roundedTDS, voltageTDS, ecValue, syncDelayMs);

  bool dataValid = (phValue >= 0.0f) && (phValue <= 14.0f)
                && (roundedTDS >= 0) && (roundedTDS <= 10000);

  // --- 3. DATA TRANSMISSION ---
  if (WiFi.status() == WL_CONNECTED && Firebase.ready()) {

    // Flush offline cache first
    if (bufferIndex > 0) {
      Serial.printf("[RECOVERY] Sending %d cached logs...\n", bufferIndex);
      for (int i = 0; i < bufferIndex; i++) {
        FirebaseJson recoveryJson;
        recoveryJson.set("ph",        offlinePHBuffer[i]);
        recoveryJson.set("tds",       offlineTDSBuffer[i]);
        recoveryJson.set("ec",        offlineECBuffer[i]);
        recoveryJson.set("timestamp", offlineTimeBuffer[i]);
        recoveryJson.set("source",    "offline_cache");
        if (!Firebase.pushJSON(fbdo2, basePath + "/history", recoveryJson)) {
          Serial.println("[WRITE ERROR recovery] " + fbdo2.errorReason());
        }
        delay(200);
      }
      bufferIndex = 0;
    }

    // Write live reading to /current
    if (dataValid) {
      FirebaseJson currentJson;
      currentJson.set("ph",        phValue);
      currentJson.set("tds",       roundedTDS);
      currentJson.set("ec",        ecValue);
      currentJson.set("timestamp", getTimestamp());
      if (!Firebase.updateNode(fbdo, basePath + "/current", currentJson)) {
        Serial.println("[WRITE ERROR current] " + fbdo.errorReason());
      }
    }

    // Heartbeat
    Firebase.setInt(fbdo,  basePath + "/status/last_seen", getTimestamp());
    Firebase.setBool(fbdo, basePath + "/status/online",    true);

    // Push to /history every 30s
    bool timeElapsed = (millis() - lastHistoryLogTime) >= historyInterval;
    if (dataValid && timeElapsed) {
      lastHistoryLogTime = millis();
      FirebaseJson jsonHistory;
      jsonHistory.set("ph",        phValue);
      jsonHistory.set("tds",       roundedTDS);
      jsonHistory.set("ec",        ecValue);
      jsonHistory.set("timestamp", getTimestamp());
      if (!Firebase.pushJSON(fbdo2, basePath + "/history", jsonHistory)) {
        Serial.println("[WRITE ERROR history] " + fbdo2.errorReason());
      }
    }

  // --- 4. OFFLINE STORAGE ---
  } else {
    bool timeElapsed = (millis() - lastHistoryLogTime) >= historyInterval;
    if (dataValid && timeElapsed) {
      lastHistoryLogTime = millis();
      if (bufferIndex < BUFFER_MAX_SIZE) {
        offlinePHBuffer[bufferIndex]   = phValue;
        offlineTDSBuffer[bufferIndex]  = roundedTDS;
        offlineECBuffer[bufferIndex]   = ecValue;
        offlineTimeBuffer[bufferIndex] = getTimestamp();
        bufferIndex++;
        Serial.printf("[OFFLINE] Logged to cache. Total: %d\n", bufferIndex);
      }
    }
  }

  Serial.println("--------------------------------------------");
  delay(syncDelayMs);
}