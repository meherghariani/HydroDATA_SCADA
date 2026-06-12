package com.example.application.ui.dashboard;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.navigation.NavigationBarView;

import com.example.application.LoginActivity;
import com.example.application.R;
import com.example.application.model.TelemetryRecord;
import com.example.application.model.UserProfile;
import com.example.application.ui.auth.HierarchySelectionActivity;
import com.example.application.ui.history.HistoryLogActivity;
import com.example.application.ui.settings.HardwareSettingsActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.Locale;

/**
 * DashboardActivity — premium dark SCADA real-time telemetry console.
 *
 * Navigation: BottomNavigationView with 4 items.
 *   • Dashboard  – stays on this screen (no-op, just re-selects)
 *   • History    – opens HistoryLogActivity (all roles)
 *   • Settings   – opens HardwareSettingsActivity (ADMIN only – item hidden for users)
 *   • Switch     – returns to HierarchySelectionActivity (all roles)
 *
 * FLAT ARCHITECTURE: reads exclusively from "water_data/current".
 * Thresholds are loaded from "water_data/settings".
 * Dynamic card states change stroke color and background based on threshold breaches.
 */
public class DashboardActivity extends AppCompatActivity {

    private static final String TAG = "DashboardActivity";

    // ── Palette constants (matches colors.xml) ────────────────────────────────
    private static final int COLOR_SAFE     = 0xFF00F0FF;   // Electric Cyan
    private static final int COLOR_WARNING  = 0xFFFFB300;   // Amber Gold
    private static final int COLOR_CRITICAL = 0xFFFF3B30;   // Neon Coral Red
    private static final int COLOR_BG_CARD  = 0xFF111622;   // Navy Charcoal
    private static final int COLOR_BG_CRIT  = 0xFF1E0A08;   // Dark Maroon
    private static final int COLOR_STROKE   = 0xFF1E2A3A;   // Default stroke
    private static final int COLOR_PH_TEXT  = 0xFF00F0FF;
    private static final int COLOR_TDS_TEXT = 0xFFFFB300;
    private static final int COLOR_EC_TEXT  = 0xFFBF5FFF;
    private static final int COLOR_AI_TEXT  = 0xFFFF6EC7;

    // ── Interval options ──────────────────────────────────────────────────────
    private static final String[] INTERVAL_LABELS = {"5 s", "30 s", "1 min", "5 min"};
    private static final long[]   INTERVAL_MS     = {5_000L, 30_000L, 60_000L, 300_000L};

    // ── Firebase ──────────────────────────────────────────────────────────────
    private FirebaseAuth       mAuth;
    private DatabaseReference  mCurrentRef;
    private DatabaseReference  mSettingsRef;
    private DatabaseReference  mAiRef;
    private ValueEventListener mDataListener;
    private ValueEventListener mSettingsListener;
    private ValueEventListener mAiListener;

    // ── Views ─────────────────────────────────────────────────────────────────
    private TextView             tvStationPath;
    private TextView             tvAlarmBanner;
    private MaterialCardView     bannerCard;
    private MaterialCardView     cardPh;
    private MaterialCardView     cardTds;
    private MaterialCardView     cardEc;
    private TextView             tvPhValue;
    private TextView             tvTdsValue;
    private TextView             tvEcValue;
    private TextView             tvPhStatus;
    private TextView             tvTdsStatus;
    private TextView             tvEcStatus;
    private Spinner              spinnerInterval;
    private TextView             tvLiveLabel;
    private View                 vStatusDot;
    private BottomNavigationView bottomNavView;
    // AI Forecast panel
    private TextView             tvPredictedPh;
    private TextView             tvPredictedTds;
    private TextView             tvPredictedEc;
    private TextView             tvAiWarning;

    // ── Throttle state ────────────────────────────────────────────────────────
    private long selectedIntervalMs = INTERVAL_MS[0];
    private long lastRepaintTimeMs  = 0L;

    // ── Latest raw data ───────────────────────────────────────────────────────
    private TelemetryRecord latestRecord = null;

    // ── Thresholds (loaded from Firebase settings) ────────────────────────────
    private double threshMinPh  = TelemetryRecord.DEFAULT_MIN_PH;
    private double threshMaxPh  = TelemetryRecord.DEFAULT_MAX_PH;
    private int    threshMinTds = TelemetryRecord.DEFAULT_MIN_TDS;
    private int    threshMaxTds = TelemetryRecord.DEFAULT_MAX_TDS;
    private double threshMinEc  = TelemetryRecord.DEFAULT_MIN_EC;
    private double threshMaxEc  = TelemetryRecord.DEFAULT_MAX_EC;

    // ── Current user role ─────────────────────────────────────────────────────
    private boolean isAdmin = false;



    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private String company;
    private String site;
    private String station;

    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        Intent intent = getIntent();
        company = intent.getStringExtra(HierarchySelectionActivity.SOCIETY_KEY);
        site    = intent.getStringExtra(HierarchySelectionActivity.SITE_KEY);
        station = intent.getStringExtra(HierarchySelectionActivity.STATION_KEY);

        // Display labels may differ from DB keys (spaces vs underscores)
        String siteLabel    = intent.getStringExtra("SITE_LABEL");
        String stationLabel = intent.getStringExtra("STATION_LABEL");
        if (siteLabel    == null) siteLabel    = site;
        if (stationLabel == null) stationLabel = station;

        if (company == null) company = "Sagemcom";
        if (site    == null) site    = "Sagemcom_Kram";
        if (station == null) station = "Station_1";
        if (siteLabel    == null) siteLabel    = site;
        if (stationLabel == null) stationLabel = station;

        // Store final display labels for UI
        final String displaySite    = siteLabel;
        final String displayStation = stationLabel;

        mAuth = FirebaseAuth.getInstance();
        if (mAuth.getCurrentUser() == null) {
            goToLogin();
            return;
        }

        bindViews();
        // Show company > site > station in the top bar
        tvStationPath.setText(company + "  ›  " + displaySite + "  ›  " + displayStation);

        // Load user role first, then wire up everything
        loadUserRoleThenSetup();
    }

    // ── View binding ──────────────────────────────────────────────────────────
    private void bindViews() {
        tvStationPath    = findViewById(R.id.tvStationPath);
        tvAlarmBanner    = findViewById(R.id.tvAlarmBanner);
        bannerCard       = findViewById(R.id.bannerCard);
        cardPh           = findViewById(R.id.cardPh);
        cardTds          = findViewById(R.id.cardTds);
        cardEc           = findViewById(R.id.cardEc);
        tvPhValue        = findViewById(R.id.tvPhValue);
        tvTdsValue       = findViewById(R.id.tvTdsValue);
        tvEcValue        = findViewById(R.id.tvEcValue);
        tvPhStatus       = findViewById(R.id.tvPhStatus);
        tvTdsStatus      = findViewById(R.id.tvTdsStatus);
        tvEcStatus       = findViewById(R.id.tvEcStatus);
        spinnerInterval  = findViewById(R.id.spinnerInterval);
        tvLiveLabel      = findViewById(R.id.tvLiveLabel);
        vStatusDot       = findViewById(R.id.vStatusDot);
        bottomNavView    = findViewById(R.id.bottomNavView);
        tvPredictedPh    = findViewById(R.id.tvPredictedPh);
        tvPredictedTds   = findViewById(R.id.tvPredictedTds);
        tvPredictedEc    = findViewById(R.id.tvPredictedEc);
        tvAiWarning      = findViewById(R.id.tvAiWarning);
    }

    // ── Role check → setup everything ────────────────────────────────────────
    /**
     * Loads the user role from Firebase and then initialises all UI components.
     * The Settings menu item in BottomNavigationView is hidden for non-admin users.
     */
    private void loadUserRoleThenSetup() {
        if (mAuth.getCurrentUser() == null) return;

        FirebaseDatabase.getInstance().getReference("users")
                .child(mAuth.getCurrentUser().getUid())
                .child("role")
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        String role = snapshot.getValue(String.class);
                        isAdmin = UserProfile.ROLE_ADMIN.equals(role) || "admin".equals(role);
                        finishSetup();
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        // Default to non-admin on error (safer)
                        isAdmin = false;
                        finishSetup();
                    }
                });
    }

    /** Called after the role is known – wires all UI components. */
    private void finishSetup() {
        setupBottomNav();
        setupIntervalSpinner();
        loadSettingsThenStartListening();
        attachAiListener();
    }

    // ── Bottom Navigation ─────────────────────────────────────────────────────
    /**
     * Sets up the BottomNavigationView:
     *  • Hides the "Settings" item for regular users (only admins see it).
     *  • Marks "Dashboard" as the currently selected item.
     *  • Handles all navigation events.
     */
    private void setupBottomNav() {
        // Hide Settings for non-admin users
        MenuItem settingsItem = bottomNavView.getMenu().findItem(R.id.nav_settings);
        if (settingsItem != null) {
            settingsItem.setVisible(isAdmin);
        }

        // Highlight the Dashboard item as the active screen
        bottomNavView.setSelectedItemId(R.id.nav_dashboard);

        // Tint the selected item with the SCADA cyan accent color
        bottomNavView.setItemIconTintList(buildNavColorStateList());
        bottomNavView.setItemTextColor(buildNavColorStateList());

        bottomNavView.setOnItemSelectedListener(item -> {
            int id = item.getItemId();

            if (id == R.id.nav_dashboard) {
                // Already on the dashboard — no action needed
                return true;

            } else if (id == R.id.nav_history) {
                launchHistory();
                // Re-select dashboard so the bottom bar reflects the correct state
                // when the user presses back from history
                bottomNavView.post(() ->
                        bottomNavView.setSelectedItemId(R.id.nav_dashboard));
                return true;

            } else if (id == R.id.nav_settings) {
                if (isAdmin) {
                    launchSettings();
                    bottomNavView.post(() ->
                            bottomNavView.setSelectedItemId(R.id.nav_dashboard));
                } else {
                    Toast.makeText(this,
                            "Access denied — admin only", Toast.LENGTH_SHORT).show();
                    bottomNavView.setSelectedItemId(R.id.nav_dashboard);
                }
                return true;

            } else if (id == R.id.nav_switch) {
                // Return to HierarchySelectionActivity
                finish();
                return true;
            }

            return false;
        });
    }

    /** Builds a ColorStateList that highlights selected nav items with SCADA cyan. */
    private ColorStateList buildNavColorStateList() {
        int[][] states = new int[][] {
                new int[] { android.R.attr.state_checked },
                new int[] { -android.R.attr.state_checked }
        };
        int[] colors = new int[] {
                COLOR_SAFE,   // selected  → electric cyan
                0xFF5A6A80    // unselected → muted grey (scada_text_secondary)
        };
        return new ColorStateList(states, colors);
    }

    // ── Interval spinner ──────────────────────────────────────────────────────
    private void setupIntervalSpinner() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, R.layout.spinner_item_scada, android.R.id.text1, INTERVAL_LABELS);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_scada);
        spinnerInterval.setAdapter(adapter);

        spinnerInterval.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                selectedIntervalMs = INTERVAL_MS[pos];
                Log.d(TAG, "Interval set to " + INTERVAL_LABELS[pos]);
                if (latestRecord != null) {
                    lastRepaintTimeMs = 0L;
                    repaintUI(latestRecord);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    // ── Load settings THEN attach data listener ───────────────────────────────
    private void loadSettingsThenStartListening() {
        String basePath = "water_data/" + company + "/" + site + "/" + station;
        mSettingsRef = FirebaseDatabase.getInstance().getReference(basePath + "/settings");

        mSettingsListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    Double  minPh  = snapshot.child("min_ph").getValue(Double.class);
                    Double  maxPh  = snapshot.child("max_ph").getValue(Double.class);
                    Integer minTds = snapshot.child("min_tds").getValue(Integer.class);
                    Integer maxTds = snapshot.child("max_tds").getValue(Integer.class);
                    Double  minEc  = snapshot.child("min_ec").getValue(Double.class);
                    Double  maxEc  = snapshot.child("max_ec").getValue(Double.class);

                    if (minPh  != null) threshMinPh  = minPh;
                    if (maxPh  != null) threshMaxPh  = maxPh;
                    if (minTds != null) threshMinTds = minTds;
                    if (maxTds != null) threshMaxTds = maxTds;
                    if (minEc  != null) threshMinEc  = minEc;
                    if (maxEc  != null) threshMaxEc  = maxEc;
                    Log.d(TAG, "Settings loaded: pH[" + threshMinPh + "-" + threshMaxPh + "]");
                }
                if (mDataListener == null) attachDataListener(basePath);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.e(TAG, "Settings cancelled: " + error.getMessage());
                if (mDataListener == null) attachDataListener(basePath);
            }
        };
        mSettingsRef.addValueEventListener(mSettingsListener);
    }

    // ── Real-time data listener ───────────────────────────────────────────────
    private void attachDataListener(String basePath) {
        mCurrentRef = FirebaseDatabase.getInstance().getReference(basePath + "/current");

        mDataListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) return;

                Double ph     = snapshot.child("ph").getValue(Double.class);
                Object tdsRaw = snapshot.child("tds").getValue();
                Double ecVal  = snapshot.child("ec").getValue(Double.class);

                if (ph == null || tdsRaw == null || ecVal == null) return;

                int tds = ((Number) tdsRaw).intValue();
                latestRecord = new TelemetryRecord(ph, tds, ecVal, System.currentTimeMillis());

                long now = System.currentTimeMillis();
                if (now - lastRepaintTimeMs >= selectedIntervalMs) {
                    lastRepaintTimeMs = now;
                    repaintUI(latestRecord);
                }
                setLiveIndicator(true);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.e(TAG, "Data listener cancelled: " + error.getMessage());
                setLiveIndicator(false);
                Toast.makeText(DashboardActivity.this,
                        "Stream error: " + error.getMessage(), Toast.LENGTH_SHORT).show();
            }
        };
        mCurrentRef.addValueEventListener(mDataListener);
    }

    // ── UI repaint ────────────────────────────────────────────────────────────
    private void repaintUI(TelemetryRecord record) {
        boolean phCrit  = record.getPh()  < threshMinPh  || record.getPh()  > threshMaxPh;
        boolean tdsCrit = record.getTds() < threshMinTds || record.getTds() > threshMaxTds;
        boolean ecCrit  = record.getEc()  < threshMinEc  || record.getEc()  > threshMaxEc;
        boolean anyCrit = phCrit || tdsCrit || ecCrit;

        // ── Metric cards ─────────────────────────────────────────────────────
        updateSensorCard(cardPh,  tvPhValue,  tvPhStatus,
                String.format(Locale.US, "%.2f", record.getPh()),  phCrit,  COLOR_PH_TEXT);

        updateSensorCard(cardTds, tvTdsValue, tvTdsStatus,
                String.valueOf(record.getTds()),                     tdsCrit, COLOR_TDS_TEXT);

        updateSensorCard(cardEc,  tvEcValue,  tvEcStatus,
                String.format(Locale.US, "%.1f", record.getEc()),  ecCrit,  COLOR_EC_TEXT);

        // ── System status banner ──────────────────────────────────────────────
        if (anyCrit) {
            tvAlarmBanner.setText("⚠  CRITICAL OUT-OF-BOUNDS — IMMEDIATE ATTENTION REQUIRED");
            tvAlarmBanner.setTextColor(COLOR_CRITICAL);
            bannerCard.setCardBackgroundColor(COLOR_BG_CRIT);
            bannerCard.setStrokeColor(COLOR_CRITICAL);
        } else {
            tvAlarmBanner.setText("●  ALL SYSTEMS NOMINAL");
            tvAlarmBanner.setTextColor(COLOR_SAFE);
            bannerCard.setCardBackgroundColor(Color.parseColor("#071215"));
            bannerCard.setStrokeColor(COLOR_SAFE);
        }

    }

    /**
     * Updates a MaterialCardView metric card with the correct SCADA state:
     *  - CRITICAL: dark maroon background, coral red stroke, red text, "CRITICAL OUT-OF-BOUNDS" badge
     *  - NOMINAL:  navy card background, default stroke, sensor accent text color
     */
    private void updateSensorCard(MaterialCardView card, TextView tvValue,
                                   TextView tvStatus, String valueText,
                                   boolean critical, int nominalTextColor) {
        tvValue.setText(valueText);

        if (critical) {
            card.setCardBackgroundColor(COLOR_BG_CRIT);
            card.setStrokeColor(COLOR_CRITICAL);
            card.setStrokeWidth(2);
            tvValue.setTextColor(COLOR_CRITICAL);
            tvStatus.setText("CRITICAL OUT-OF-BOUNDS");
            tvStatus.setTextColor(Color.WHITE);                        // white text
            tvStatus.setBackgroundColor(COLOR_CRITICAL);               // solid red bg
        } else {
            card.setCardBackgroundColor(COLOR_BG_CARD);
            card.setStrokeColor(COLOR_STROKE);
            card.setStrokeWidth(1);
            tvValue.setTextColor(nominalTextColor);
            tvStatus.setText("NOMINAL");
            tvStatus.setTextColor(COLOR_SAFE);
            tvStatus.setBackgroundColor(Color.parseColor("#071215"));
        }
    }

    // ── Live indicator ────────────────────────────────────────────────────────
    private void setLiveIndicator(boolean online) {
        int color = online ? COLOR_SAFE : COLOR_CRITICAL;
        vStatusDot.setBackgroundTintList(ColorStateList.valueOf(color));
        tvLiveLabel.setText(online ? "ONLINE" : "OFFLINE");
        tvLiveLabel.setTextColor(color);
    }

    // ── Navigation ────────────────────────────────────────────────────────────
    private void launchHistory() {
        Intent histIntent = new Intent(DashboardActivity.this, HistoryLogActivity.class);
        histIntent.putExtra(HierarchySelectionActivity.SOCIETY_KEY, company);
        histIntent.putExtra(HierarchySelectionActivity.SITE_KEY,    site);
        histIntent.putExtra(HierarchySelectionActivity.STATION_KEY, station);
        startActivity(histIntent);
    }

    private void launchSettings() {
        Intent settingsIntent = new Intent(DashboardActivity.this, HardwareSettingsActivity.class);
        settingsIntent.putExtra(HierarchySelectionActivity.SOCIETY_KEY, company);
        settingsIntent.putExtra(HierarchySelectionActivity.SITE_KEY,    site);
        settingsIntent.putExtra(HierarchySelectionActivity.STATION_KEY, station);
        startActivity(settingsIntent);
    }

    private void goToLogin() {
        Intent intent = new Intent(DashboardActivity.this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    // ── Cloud AI Forecast Firebase listener ──────────────────────────────────
    private void attachAiListener() {
        String aiPath = "water_data/" + company + "/" + site + "/" + station + "/ai_predictions";
        mAiRef = FirebaseDatabase.getInstance().getReference(aiPath);

        mAiListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) return;

                Double predPh  = snapshot.child("predicted_ph").getValue(Double.class);
                Double predTds = snapshot.child("predicted_tds").getValue(Double.class);
                Double predEc  = snapshot.child("predicted_ec").getValue(Double.class);

                if (predPh != null) {
                    tvPredictedPh.setText(String.format(Locale.US, "%.2f", predPh));
                }
                if (predTds != null) {
                    tvPredictedTds.setText(String.format(Locale.US, "%.0f", predTds));
                }
                if (predEc != null) {
                    tvPredictedEc.setText(String.format(Locale.US, "%.1f", predEc));
                }

                // Show warning badge if predicted pH or TDS is out of range
                boolean aiWarn = false;
                if (predPh  != null) aiWarn |= predPh  < threshMinPh  || predPh  > threshMaxPh;
                if (predTds != null) aiWarn |= predTds < threshMinTds  || predTds > threshMaxTds;
                tvAiWarning.setVisibility(aiWarn ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.e(TAG, "AI listener cancelled: " + error.getMessage());
            }
        };
        mAiRef.addValueEventListener(mAiListener);
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────
    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        if (mCurrentRef  != null && mDataListener    != null)
            mCurrentRef.removeEventListener(mDataListener);
        if (mSettingsRef != null && mSettingsListener != null)
            mSettingsRef.removeEventListener(mSettingsListener);
        if (mAiRef != null && mAiListener != null)
            mAiRef.removeEventListener(mAiListener);
    }
}
