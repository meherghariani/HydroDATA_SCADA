package com.example.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AlertEvaluator {

    public enum Level { NOMINAL, WARNING, CRITICAL }

    public static class AlertState {
        public final Level level;
        public final String details;
        public AlertState(Level l, String d) { level = l; details = d; }
    }

    private static final double WARNING_MARGIN = 0.10; // 10%

    public static AlertState evaluate(double ph, int tds, double ec,
                                      double minPh, double maxPh,
                                      int minTds, int maxTds,
                                      double minEc, double maxEc) {

        List<String> criticalItems  = new ArrayList<>();
        List<String> warningItems   = new ArrayList<>();

        // ── pH ────────────────────────────────────────────────────────────────
        double phRange = maxPh - minPh;
        if (ph < minPh || ph > maxPh) {
            criticalItems.add(String.format(Locale.US,
                    "pH %.2f exceeds range [%.1f – %.1f]", ph, minPh, maxPh));
        } else {
            double marginLow  = minPh + phRange * WARNING_MARGIN;
            double marginHigh = maxPh - phRange * WARNING_MARGIN;
            if (ph <= marginLow || ph >= marginHigh) {
                warningItems.add(String.format(Locale.US,
                        "pH %.2f approaching limit [%.1f – %.1f]", ph, minPh, maxPh));
            }
        }

        // ── TDS ───────────────────────────────────────────────────────────────
        double tdsRange = maxTds - minTds;
        if (tds < minTds || tds > maxTds) {
            criticalItems.add(String.format(Locale.US,
                    "TDS %d ppm exceeds range [%d – %d]", tds, minTds, maxTds));
        } else if (tdsRange > 0) {
            double tdsMarginHigh = maxTds - tdsRange * WARNING_MARGIN;
            double tdsMarginLow  = minTds + tdsRange * WARNING_MARGIN;
            if (tds >= tdsMarginHigh || tds <= tdsMarginLow) {
                warningItems.add(String.format(Locale.US,
                        "TDS %d ppm approaching limit [%d – %d]", tds, minTds, maxTds));
            }
        }

        // ── EC ────────────────────────────────────────────────────────────────
        double ecRange = maxEc - minEc;
        if (ec < minEc || ec > maxEc) {
            criticalItems.add(String.format(Locale.US,
                    "EC %.1f µS/cm exceeds range [%.0f – %.0f]", ec, minEc, maxEc));
        } else if (ecRange > 0) {
            double ecMarginHigh = maxEc - ecRange * WARNING_MARGIN;
            double ecMarginLow  = minEc + ecRange * WARNING_MARGIN;
            if (ec >= ecMarginHigh || ec <= ecMarginLow) {
                warningItems.add(String.format(Locale.US,
                        "EC %.1f µS/cm approaching limit [%.0f – %.0f]", ec, minEc, maxEc));
            }
        }

        // ── Result ────────────────────────────────────────────────────────────
        if (!criticalItems.isEmpty()) {
            return new AlertState(Level.CRITICAL, join(criticalItems));
        } else if (!warningItems.isEmpty()) {
            return new AlertState(Level.WARNING, join(warningItems));
        } else {
            return new AlertState(Level.NOMINAL, "");
        }
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append("• ").append(items.get(i));
        }
        return sb.toString();
    }
}
