package com.example.application;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;

/**
 * RealTimeAlertService — runs in the background while the app process is alive
 * and maintains a persistent Firebase listener to monitor all stations for the
 * user's company in REAL-TIME.
 *
 * Uses the reusable AlertEvaluator to check thresholds and only triggers
 * a notification if the severity level INCREASES or changes.
 */
public class RealTimeAlertService extends Service {

    private static final String TAG = "RealTimeAlertService";

    private DatabaseReference mCompanyRef;
    private ValueEventListener mCompanyListener;

    // Map to track the last known state of each station to prevent spamming notifications
    // Key: stationKey (e.g., "Site 1/Station 1")
    private final Map<String, AlertEvaluator.Level> lastStateMap = new HashMap<>();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String company = null;
        if (intent != null) {
            company = intent.getStringExtra("company");
        }

        if (company != null && !company.isEmpty()) {
            startListening(company);
        } else {
            // If no company passed, try to fetch from Firebase Profile
            fetchCompanyAndStart();
        }

        return START_STICKY; // Restart if killed
    }

    private void fetchCompanyAndStart() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            stopSelf();
            return;
        }

        FirebaseDatabase.getInstance().getReference("users").child(user.getUid())
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snap) {
                        if (snap.exists()) {
                            String c = snap.child("company").getValue(String.class);
                            String status = snap.child("status").getValue(String.class);
                            if ("approved".equals(status) && c != null && !c.isEmpty() && !"N/A".equals(c)) {
                                startListening(c);
                                return;
                            }
                        }
                        stopSelf();
                    }
                    @Override public void onCancelled(DatabaseError error) { stopSelf(); }
                });
    }

    private void startListening(String company) {
        if (mCompanyListener != null) return; // Already listening

        Log.d(TAG, "Starting real-time monitoring for company: " + company);
        NotificationHelper.createNotificationChannels(this);

        String path = "water_data/" + company;
        mCompanyRef = FirebaseDatabase.getInstance().getReference(path);

        mCompanyListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot companySnap) {
                if (!companySnap.exists()) return;

                // Iterate sites -> stations
                for (DataSnapshot siteSnap : companySnap.getChildren()) {
                    String siteName = siteSnap.getKey();
                    for (DataSnapshot stationSnap : siteSnap.getChildren()) {
                        String stationName = stationSnap.getKey();
                        
                        // Ignore the history node to save processing time
                        if ("history".equals(stationName) || "settings".equals(stationName)) continue;

                        DataSnapshot currentSnap = stationSnap.child("current");
                        DataSnapshot settingsSnap = stationSnap.child("settings");

                        if (!currentSnap.exists()) continue;

                        Double ph = currentSnap.child("ph").getValue(Double.class);
                        Object tdsRaw = currentSnap.child("tds").getValue();
                        Double ec = currentSnap.child("ec").getValue(Double.class);

                        if (ph == null || tdsRaw == null) continue;

                        int tdsInt = ((Number) tdsRaw).intValue();
                        double ecVal = (ec != null) ? ec : 0.0;

                        // Thresholds
                        double minPh = getDouble(settingsSnap, "min_ph", 6.5);
                        double maxPh = getDouble(settingsSnap, "max_ph", 8.5);
                        int minTds = getInt(settingsSnap, "min_tds", 0);
                        int maxTds = getInt(settingsSnap, "max_tds", 500);
                        double minEc = getDouble(settingsSnap, "min_ec", 0.0);
                        double maxEc = getDouble(settingsSnap, "max_ec", 1500.0);

                        String mapKey = siteName + "/" + stationName;

                        AlertEvaluator.AlertState state = AlertEvaluator.evaluate(
                                ph, tdsInt, ecVal,
                                minPh, maxPh, minTds, maxTds, minEc, maxEc);

                        AlertEvaluator.Level previousLevel = lastStateMap.get(mapKey);
                        if (previousLevel == null) previousLevel = AlertEvaluator.Level.NOMINAL;

                        // Fire notification if severity INCREASED or if it's the first time and already bad
                        if (state.level != previousLevel) {
                            if (state.level == AlertEvaluator.Level.CRITICAL) {
                                NotificationHelper.sendCriticalAlert(
                                        getApplicationContext(), stationName, ph, tdsInt, ecVal, state.details);
                            } else if (state.level == AlertEvaluator.Level.WARNING && previousLevel == AlertEvaluator.Level.NOMINAL) {
                                NotificationHelper.sendWarningAlert(
                                        getApplicationContext(), stationName, ph, tdsInt, ecVal, state.details);
                            }
                            // Store new state
                            lastStateMap.put(mapKey, state.level);
                        }
                    }
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.e(TAG, "Real-time listener failed", error.toException());
            }
        };

        mCompanyRef.addValueEventListener(mCompanyListener);
    }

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

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (mCompanyRef != null && mCompanyListener != null) {
            mCompanyRef.removeEventListener(mCompanyListener);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) { return null; }
}
