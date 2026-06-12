package com.example.application.model;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Represents a single telemetry reading pushed by the ESP32 hardware
 * to Firebase Realtime Database under water_data/{company}/{site}/{station}/current
 * and logged under .../history/{pushId}.
 */
public class TelemetryRecord {

    // ── Firebase-deserializable fields (must be public or have getters/setters) ──
    private double ph;
    private int tds;
    private double ec;
    private long timestamp;

    // ── Default threshold constants (may be overridden by station settings) ──
    public static final double DEFAULT_MIN_PH  = 6.5;
    public static final double DEFAULT_MAX_PH  = 8.5;
    public static final int    DEFAULT_MIN_TDS = 0;
    public static final int    DEFAULT_MAX_TDS = 500;
    public static final double DEFAULT_MIN_EC  = 0.0;
    public static final double DEFAULT_MAX_EC  = 1500.0;

    // ── No-arg constructor required by Firebase ──
    public TelemetryRecord() {}

    // ── Full constructor ──
    public TelemetryRecord(double ph, int tds, double ec, long timestamp) {
        this.ph        = ph;
        this.tds       = tds;
        this.ec        = ec;
        this.timestamp = timestamp;
    }

    // ── Getters ──
    public double getPh()        { return ph; }
    public int    getTds()       { return tds; }
    public double getEc()        { return ec; }
    public long   getTimestamp() { return timestamp; }

    // ── Setters ──
    public void setPh(double ph)            { this.ph = ph; }
    public void setTds(int tds)             { this.tds = tds; }
    public void setEc(double ec)            { this.ec = ec; }
    public void setTimestamp(long timestamp){ this.timestamp = timestamp; }

    // ── Business Logic ──

    /**
     * Returns true if ANY sensor value falls outside the provided safety boundaries.
     */
    public boolean isCritical(double minPh, double maxPh,
                               int minTds, int maxTds,
                               double minEc, double maxEc) {
        if (ph  < minPh  || ph  > maxPh)  return true;
        if (tds < minTds || tds > maxTds) return true;
        if (ec  < minEc  || ec  > maxEc)  return true;
        return false;
    }

    /**
     * Convenience overload using default thresholds.
     */
    public boolean isCritical() {
        return isCritical(DEFAULT_MIN_PH, DEFAULT_MAX_PH,
                          DEFAULT_MIN_TDS, DEFAULT_MAX_TDS,
                          DEFAULT_MIN_EC, DEFAULT_MAX_EC);
    }

    /**
     * Returns a human-readable date-time string for the UNIX epoch timestamp.
     * Example output: "02 Jun 2026 20:15:33"
     */
    public String getFormattedTimestamp() {
        if (timestamp <= 0) return "N/A";
        long msTime = timestamp;
        // If timestamp is less than 10^11 (which corresponds to year 1973 if in ms), it's likely in seconds
        if (timestamp < 100000000000L) {
            msTime = timestamp * 1000L;
        }
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.US);
        return sdf.format(new Date(msTime));
    }

    /**
     * Returns a status label based on parameterised thresholds.
     */
    public String getStatusLabel(double minPh, double maxPh,
                                  int minTds, int maxTds,
                                  double minEc, double maxEc) {
        return isCritical(minPh, maxPh, minTds, maxTds, minEc, maxEc) ? "CRITICAL" : "SAFE";
    }

    /**
     * Returns a status label using default thresholds.
     */
    public String getStatusLabel() {
        return isCritical() ? "CRITICAL" : "SAFE";
    }

    @Override
    public String toString() {
        return "TelemetryRecord{ph=" + ph + ", tds=" + tds + ", ec=" + ec
                + ", timestamp=" + getFormattedTimestamp() + "}";
    }
}
