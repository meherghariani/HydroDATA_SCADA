package com.example.application;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import com.example.application.ui.auth.HierarchySelectionActivity;

/**
 * NotificationHelper — manages two alert notification channels:
 *
 *   ⚠ WARNING  (CHANNEL_WARNING)  — values are APPROACHING the safety limits
 *                                    (within the configurable warning margin).
 *   🔴 CRITICAL (CHANNEL_CRITICAL) — values have EXCEEDED the safety limits.
 *
 * Each level has a unique notification ID so both can appear simultaneously
 * without replacing each other.
 *
 * Called from WaterQualityWorker during periodic background checks.
 */
public class NotificationHelper {

    // ── Channels ──────────────────────────────────────────────────────────────
    public static final String CHANNEL_WARNING  = "hydro_data_warnings";
    public static final String CHANNEL_CRITICAL = "hydro_data_critical";

    // ── Notification IDs (unique per level) ───────────────────────────────────
    private static final int NOTIF_ID_WARNING  = 2001;
    private static final int NOTIF_ID_CRITICAL = 2002;

    // ─────────────────────────────────────────────────────────────────────────
    /**
     * Creates both notification channels (safe to call multiple times — system
     * ignores duplicate channel registrations after the first call on API 26+).
     */
    public static void createNotificationChannels(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null) return;

            // WARNING channel — high importance, vibrate
            NotificationChannel warnChannel = new NotificationChannel(
                    CHANNEL_WARNING,
                    "Water Quality Warnings",
                    NotificationManager.IMPORTANCE_HIGH
            );
            warnChannel.setDescription("Alerts when sensor values are approaching safety limits.");
            warnChannel.enableVibration(true);
            warnChannel.setShowBadge(true);
            manager.createNotificationChannel(warnChannel);

            // CRITICAL channel — max importance, vibrate + sound
            NotificationChannel critChannel = new NotificationChannel(
                    CHANNEL_CRITICAL,
                    "Water Quality Critical Alerts",
                    NotificationManager.IMPORTANCE_HIGH
            );
            critChannel.setDescription("Alerts when sensor values have exceeded safety limits.");
            critChannel.enableVibration(true);
            critChannel.setShowBadge(true);
            manager.createNotificationChannel(critChannel);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    /**
     * Fires a ⚠ WARNING notification — values are CLOSE to the limits but
     * have not yet exceeded them.
     *
     * @param context    application context
     * @param stationKey station identifier string (e.g. "Station_1")
     * @param ph         current pH reading
     * @param tds        current TDS reading (ppm)
     * @param ec         current EC reading (µS/cm)
     * @param details    human-readable description of which values are near-limit
     */
    public static void sendWarningAlert(Context context,
                                        String stationKey,
                                        double ph, int tds, double ec,
                                        String details) {
        PendingIntent pi = buildPendingIntent(context);

        String title = "⚠ Water Quality Warning — " + stationKey;
        String body  = String.format(
                java.util.Locale.US,
                "Values approaching limits!  pH: %.2f | TDS: %d ppm | EC: %.1f µS/cm\n%s",
                ph, tds, ec, details);

        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, CHANNEL_WARNING)
                        .setSmallIcon(R.drawable.ic_water_drop)
                        .setContentTitle(title)
                        .setContentText(body)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setContentIntent(pi)
                        .setAutoCancel(true);

        notify(context, NOTIF_ID_WARNING, builder);
    }

    // ─────────────────────────────────────────────────────────────────────────
    /**
     * Fires a 🔴 CRITICAL notification — values have EXCEEDED the safety limits.
     *
     * @param context    application context
     * @param stationKey station identifier string (e.g. "Station_1")
     * @param ph         current pH reading
     * @param tds        current TDS reading (ppm)
     * @param ec         current EC reading (µS/cm)
     * @param details    human-readable description of which values exceeded
     */
    public static void sendCriticalAlert(Context context,
                                          String stationKey,
                                          double ph, int tds, double ec,
                                          String details) {
        PendingIntent pi = buildPendingIntent(context);

        String title = "🔴 CRITICAL ALERT — " + stationKey;
        String body  = String.format(
                java.util.Locale.US,
                "Values OUT OF BOUNDS!  pH: %.2f | TDS: %d ppm | EC: %.1f µS/cm\n%s",
                ph, tds, ec, details);

        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, CHANNEL_CRITICAL)
                        .setSmallIcon(R.drawable.ic_water_drop)
                        .setContentTitle(title)
                        .setContentText(body)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setContentIntent(pi)
                        .setAutoCancel(true);

        notify(context, NOTIF_ID_CRITICAL, builder);
    }

    // ─────────────────────────────────────────────────────────────────────────
    /** @deprecated Use sendWarningAlert or sendCriticalAlert instead. */
    @Deprecated
    public static void createNotificationChannel(Context context) {
        createNotificationChannels(context);
    }

    /** @deprecated Use sendWarningAlert or sendCriticalAlert instead. */
    @Deprecated
    public static void sendWaterQualityAlert(Context context, double ph, int tds, double ec) {
        sendCriticalAlert(context, "Station", ph, tds, ec, "Values exceeded safety limits.");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private static PendingIntent buildPendingIntent(Context context) {
        Intent intent = new Intent(context, HierarchySelectionActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void notify(Context context, int id, NotificationCompat.Builder builder) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(id, builder.build());
        }
    }
}
