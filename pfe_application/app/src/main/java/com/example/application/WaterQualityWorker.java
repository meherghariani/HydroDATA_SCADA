package com.example.application;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * WaterQualityWorker — background WorkManager task that periodically checks
 * live telemetry for all stations in the user's company and fires:
 *
 *   ⚠ WARNING notification  — when any value is within the "warning zone"
 *                              (approaching the threshold but not yet exceeded).
 *   🔴 CRITICAL notification — when any value has exceeded the threshold.
 *
 * Thresholds are read from each station's "settings" node in Firebase.
 * Falls back to hardcoded defaults when no settings are present.
 *
 * The warning zone is defined as within WARNING_MARGIN_PERCENT (10%) of the limit.
 * For example, with MAX_TDS = 500: warning fires when TDS ≥ 450.
 *
 * Runs every 15 minutes (scheduled in MyApplication).
 * Uses Tasks.await() for synchronous Firebase reads on the worker thread.
 */
public class WaterQualityWorker extends Worker {

    private static final String TAG = "WaterQualityWorker";

    /** How close to a threshold (as a fraction) triggers a WARNING. */
    private static final double WARNING_MARGIN = 0.10;   // 10 %

    // Default safety thresholds — used when no Firebase settings are present
    private static final double DEFAULT_MIN_PH  = 6.5;
    private static final double DEFAULT_MAX_PH  = 8.5;
    private static final int    DEFAULT_MIN_TDS = 0;
    private static final int    DEFAULT_MAX_TDS = 500;
    private static final double DEFAULT_MIN_EC  = 0.0;
    private static final double DEFAULT_MAX_EC  = 1500.0;

    public WaterQualityWorker(@NonNull Context context,
                               @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    // ─────────────────────────────────────────────────────────────────────────
    @NonNull
    @Override
    public Result doWork() {
        if (!NetworkUtils.isNetworkAvailable(getApplicationContext())) {
            Log.w(TAG, "No network — retrying later.");
            return Result.retry();
        }

        try {
            FirebaseAuth auth = FirebaseAuth.getInstance();
            FirebaseUser currentUser = auth.getCurrentUser();
            if (currentUser == null) {
                Log.d(TAG, "No active session — skipping background check.");
                return Result.success();
            }

            // Fetch user profile to get company + approval status
            DatabaseReference userRef = FirebaseDatabase.getInstance()
                    .getReference("users")
                    .child(currentUser.getUid());

            DataSnapshot userSnap = Tasks.await(userRef.get());
            if (!userSnap.exists()) {
                Log.w(TAG, "User profile not found.");
                return Result.success();
            }

            String company = userSnap.child("company").getValue(String.class);
            String status  = userSnap.child("status").getValue(String.class);

            if (!"approved".equals(status) || company == null
                    || company.isEmpty() || "N/A".equals(company)) {
                Log.d(TAG, "User not approved or company unknown — skipping.");
                return Result.success();
            }

            // Ensure both notification channels exist
            NotificationHelper.createNotificationChannels(getApplicationContext());

            // Scan all stations for this company
            checkCompanyStations(company);
            return Result.success();

        } catch (Exception e) {
            Log.e(TAG, "Worker failed: ", e);
            return Result.failure();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    /**
     * Iterates water_data/{company}/{site}/{station} nodes.
     * For each station, reads its settings thresholds AND its current readings,
     * then classifies the state as CRITICAL, WARNING, or NOMINAL.
     */
    private void checkCompanyStations(String company) {
        String dataPath = "water_data/" + company;
        try {
            DatabaseReference companyRef =
                    FirebaseDatabase.getInstance().getReference(dataPath);
            DataSnapshot companySnap = Tasks.await(companyRef.get());

            if (!companySnap.exists()) {
                Log.w(TAG, "No data at " + dataPath);
                return;
            }

            // Iterate sites → stations
            for (DataSnapshot siteSnap : companySnap.getChildren()) {
                String siteName = siteSnap.getKey();

                for (DataSnapshot stationSnap : siteSnap.getChildren()) {
                    String stationName = stationSnap.getKey();

                    // Skip non-station children (e.g. "settings" at site level)
                    DataSnapshot currentSnap  = stationSnap.child("current");
                    DataSnapshot settingsSnap = stationSnap.child("settings");
                    if (!currentSnap.exists()) continue;

                    // ── Read current values ───────────────────────────────────
                    Double ph    = currentSnap.child("ph").getValue(Double.class);
                    Object tdsRaw = currentSnap.child("tds").getValue();
                    Double ec    = currentSnap.child("ec").getValue(Double.class);

                    if (ph == null || tdsRaw == null) {
                        Log.w(TAG, "Incomplete data at " + stationName);
                        continue;
                    }
                    int    tdsInt = ((Number) tdsRaw).intValue();
                    double ecVal  = (ec != null) ? ec : 0.0;

                    // ── Load thresholds (Firebase settings or defaults) ───────
                    double minPh  = getDouble(settingsSnap, "min_ph",  DEFAULT_MIN_PH);
                    double maxPh  = getDouble(settingsSnap, "max_ph",  DEFAULT_MAX_PH);
                    int    minTds = getInt   (settingsSnap, "min_tds", DEFAULT_MIN_TDS);
                    int    maxTds = getInt   (settingsSnap, "max_tds", DEFAULT_MAX_TDS);
                    double minEc  = getDouble(settingsSnap, "min_ec",  DEFAULT_MIN_EC);
                    double maxEc  = getDouble(settingsSnap, "max_ec",  DEFAULT_MAX_EC);

                    String stationKey = company + " › " + siteName + " › " + stationName;

                    // ── Evaluate state ────────────────────────────────────────
                    AlertEvaluator.AlertState state = AlertEvaluator.evaluate(
                            ph, tdsInt, ecVal,
                            minPh, maxPh, minTds, maxTds, minEc, maxEc);

                    Log.d(TAG, stationKey + " — " + state.level
                            + "  pH=" + ph + " TDS=" + tdsInt + " EC=" + ecVal);

                    if (state.level == AlertEvaluator.Level.CRITICAL) {
                        NotificationHelper.sendCriticalAlert(
                                getApplicationContext(),
                                stationName, ph, tdsInt, ecVal,
                                state.details);

                    } else if (state.level == AlertEvaluator.Level.WARNING) {
                        NotificationHelper.sendWarningAlert(
                                getApplicationContext(),
                                stationName, ph, tdsInt, ecVal,
                                state.details);
                    }
                }
            }

        } catch (Exception e) {
            Log.e(TAG, "Error reading " + dataPath, e);
        }
    }



    // ─────────────────────────────────────────────────────────────────────────
    // Firebase snapshot helpers
    // ─────────────────────────────────────────────────────────────────────────

    private static double getDouble(DataSnapshot snap, String key, double def) {
        if (snap == null || !snap.exists()) return def;
        Double v = snap.child(key).getValue(Double.class);
        return (v != null) ? v : def;
    }

    private static int getInt(DataSnapshot snap, String key, int def) {
        if (snap == null || !snap.exists()) return def;
        Integer v = snap.child(key).getValue(Integer.class);
        if (v != null) return v;
        Double vd = snap.child(key).getValue(Double.class);
        return (vd != null) ? vd.intValue() : def;
    }


}
