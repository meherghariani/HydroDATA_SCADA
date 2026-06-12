package com.example.application.ui.settings;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.application.R;
import com.example.application.ui.auth.HierarchySelectionActivity;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import android.content.res.ColorStateList;
import android.view.MenuItem;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.example.application.ui.history.HistoryLogActivity;
import com.example.application.ui.dashboard.DashboardActivity;
import com.example.application.model.UserProfile;

import java.util.HashMap;
import java.util.Map;

/**
 * HardwareSettingsActivity — reads and writes station-specific threshold
 * configuration to Firebase at:
 *   water_data/{company}/{site}/{station}/settings/
 *
 * Provides SeekBar + numeric label pairs for:
 *   - pH  : min_ph, max_ph   (range 0–14, precision 0.1)
 *   - TDS : min_tds, max_tds (range 0–1000 ppm)
 *   - EC  : min_ec,  max_ec  (range 0–2000 µS/cm)
 *
 * Also allows configuring the ESP32 telemetry upload interval via a
 * Spinner, which writes to settings/sync_delay_seconds.
 */
public class HardwareSettingsActivity extends AppCompatActivity {

    private static final String TAG = "HardwareSettings";

    // ── Sync delay options ────────────────────────────────────────────────────
    private static final String[] SYNC_LABELS   = {"5 s", "10 s", "30 s", "1 min", "5 min"};
    private static final int[]    SYNC_SECONDS  = {5, 10, 30, 60, 300};

    // ── Views — pH ────────────────────────────────────────────────────────────
    private SeekBar seekMinPh;
    private SeekBar seekMaxPh;
    private TextView tvMinPhVal;
    private TextView tvMaxPhVal;

    // ── Views — TDS ───────────────────────────────────────────────────────────
    private SeekBar seekMinTds;
    private SeekBar seekMaxTds;
    private TextView tvMinTdsVal;
    private TextView tvMaxTdsVal;

    // ── Views — EC ────────────────────────────────────────────────────────────
    private SeekBar seekMinEc;
    private SeekBar seekMaxEc;
    private TextView tvMinEcVal;
    private TextView tvMaxEcVal;

    // ── Views — Sync ──────────────────────────────────────────────────────────
    private Spinner spinnerSyncDelay;
    private int     selectedSyncSeconds = SYNC_SECONDS[0];

    // ── Views — Actions ───────────────────────────────────────────────────────
    private Button   btnSaveSettings;
    private Button   btnResetDefaults;
    private ImageView btnBack;
    private TextView tvSettingsPath;
    private BottomNavigationView bottomNavView;

    // ── Firebase ─────────────────────────────────────────────────────────────
    private DatabaseReference mSettingsRef;
    private ValueEventListener mSettingsListener;

    // ── Station context ───────────────────────────────────────────────────────
    private String company;
    private String site;
    private String station;

    // ── Current in-memory values ──────────────────────────────────────────────
    // pH precision: seekbar max=140 maps to 0.0–14.0 (divide by 10)
    // TDS seekbar max=1000 maps to 0–1000 ppm (1:1)
    // EC  seekbar max=2000 maps to 0–2000 µS/cm (1:1)

    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hardware_settings);

        Intent intent = getIntent();
        company = intent.getStringExtra(HierarchySelectionActivity.SOCIETY_KEY);
        site    = intent.getStringExtra(HierarchySelectionActivity.SITE_KEY);
        station = intent.getStringExtra(HierarchySelectionActivity.STATION_KEY);

        if (company == null) company = "All Companies";
        if (site == null) site = "All Sites";
        if (station == null) station = "Unified Station";

        bindViews();
        setupBottomNav();
        setupSeekBars();
        setupSyncSpinner();
        setupButtons();
        loadCurrentSettings();
    }

    // ── View binding ─────────────────────────────────────────────────────────
    private void bindViews() {
        btnBack       = findViewById(R.id.btnBack);
        tvSettingsPath = findViewById(R.id.tvSettingsPath);

        seekMinPh   = findViewById(R.id.seekMinPh);
        seekMaxPh   = findViewById(R.id.seekMaxPh);
        tvMinPhVal  = findViewById(R.id.tvMinPhVal);
        tvMaxPhVal  = findViewById(R.id.tvMaxPhVal);

        seekMinTds  = findViewById(R.id.seekMinTds);
        seekMaxTds  = findViewById(R.id.seekMaxTds);
        tvMinTdsVal = findViewById(R.id.tvMinTdsVal);
        tvMaxTdsVal = findViewById(R.id.tvMaxTdsVal);

        seekMinEc   = findViewById(R.id.seekMinEc);
        seekMaxEc   = findViewById(R.id.seekMaxEc);
        tvMinEcVal  = findViewById(R.id.tvMinEcVal);
        tvMaxEcVal  = findViewById(R.id.tvMaxEcVal);

        spinnerSyncDelay = findViewById(R.id.spinnerSyncDelay);
        btnSaveSettings  = findViewById(R.id.btnSaveSettings);
        btnResetDefaults = findViewById(R.id.btnResetDefaults);
        bottomNavView    = findViewById(R.id.bottomNavView);

        tvSettingsPath.setText(company + " › " + site + " › " + station);
        btnBack.setOnClickListener(v -> finish());
    }

    // ── Bottom Navigation ───────────────────────────────────────────────────────────────────────────
    private void setupBottomNav() {
        // Highlight Settings as the active tab
        bottomNavView.setSelectedItemId(R.id.nav_settings);

        // Apply SCADA cyan for selected, grey for unselected
        int[][] states = { new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked} };
        int[] colors  = { 0xFF00F0FF, 0xFF5A6A80 };
        ColorStateList csl = new ColorStateList(states, colors);
        bottomNavView.setItemIconTintList(csl);
        bottomNavView.setItemTextColor(csl);

        // This screen is admin-only by design, so the item should be visible.
        MenuItem settingsItem = bottomNavView.getMenu().findItem(R.id.nav_settings);
        if (settingsItem != null) settingsItem.setVisible(true);

        bottomNavView.setOnItemSelectedListener(item -> {
            int id = item.getItemId();

            if (id == R.id.nav_settings) {
                // Already here
                return true;

            } else if (id == R.id.nav_dashboard) {
                // Go back to the Dashboard
                finish();
                return true;

            } else if (id == R.id.nav_history) {
                Intent i = new Intent(HardwareSettingsActivity.this, HistoryLogActivity.class);
                i.putExtra(HierarchySelectionActivity.SOCIETY_KEY, company);
                i.putExtra(HierarchySelectionActivity.SITE_KEY,    site);
                i.putExtra(HierarchySelectionActivity.STATION_KEY, station);
                startActivity(i);
                finish();
                return true;

            } else if (id == R.id.nav_switch) {
                // Finish all activities back to HierarchySelection
                Intent i = new Intent(HardwareSettingsActivity.this, HierarchySelectionActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
                finish();
                return true;
            }
            return false;
        });
    }

    // ── SeekBar wiring ────────────────────────────────────────────────────────
    private void setupSeekBars() {
        // pH (0–14.0, precision 0.1 → seekbar 0–140)
        seekMinPh.setMax(140);
        seekMinPh.setProgress(65); // default 6.5
        tvMinPhVal.setText("6.5");
        seekMinPh.setOnSeekBarChangeListener(seekBarListener(tvMinPhVal, true));

        seekMaxPh.setMax(140);
        seekMaxPh.setProgress(85); // default 8.5
        tvMaxPhVal.setText("8.5");
        seekMaxPh.setOnSeekBarChangeListener(seekBarListener(tvMaxPhVal, true));

        // TDS (0–1000 ppm, 1:1)
        seekMinTds.setMax(1000);
        seekMinTds.setProgress(0);
        tvMinTdsVal.setText("0");
        seekMinTds.setOnSeekBarChangeListener(seekBarListener(tvMinTdsVal, false));

        seekMaxTds.setMax(1000);
        seekMaxTds.setProgress(500);
        tvMaxTdsVal.setText("500");
        seekMaxTds.setOnSeekBarChangeListener(seekBarListener(tvMaxTdsVal, false));

        // EC (0–2000 µS/cm, 1:1)
        seekMinEc.setMax(2000);
        seekMinEc.setProgress(0);
        tvMinEcVal.setText("0");
        seekMinEc.setOnSeekBarChangeListener(seekBarListener(tvMinEcVal, false));

        seekMaxEc.setMax(2000);
        seekMaxEc.setProgress(1500);
        tvMaxEcVal.setText("1500");
        seekMaxEc.setOnSeekBarChangeListener(seekBarListener(tvMaxEcVal, false));
    }

    /**
     * Factory for SeekBar.OnSeekBarChangeListener that mirrors the value to a TextView.
     *
     * @param label    the TextView to update
     * @param isPh     if true, divide progress by 10 (for pH 0.1 precision)
     */
    private SeekBar.OnSeekBarChangeListener seekBarListener(TextView label, boolean isPh) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isPh) {
                    label.setText(String.format(java.util.Locale.US, "%.1f", progress / 10.0));
                } else {
                    label.setText(String.valueOf(progress));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
    }

    // ── Sync spinner ──────────────────────────────────────────────────────────
    private void setupSyncSpinner() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, R.layout.spinner_item_scada, android.R.id.text1, SYNC_LABELS);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_scada);
        spinnerSyncDelay.setAdapter(adapter);

        spinnerSyncDelay.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                selectedSyncSeconds = SYNC_SECONDS[pos];
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    // ── Buttons ───────────────────────────────────────────────────────────────
    private void setupButtons() {
        btnSaveSettings.setOnClickListener(v -> saveSettings());
        btnResetDefaults.setOnClickListener(v -> resetToDefaults());
    }

    // ── Load existing settings from Firebase ──────────────────────────────────
    private void loadCurrentSettings() {
        String settingsPath = "water_data/" + company + "/" + site + "/" + station + "/settings";
        mSettingsRef = FirebaseDatabase.getInstance().getReference(settingsPath);

        mSettingsListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) return;

                Double minPh  = snapshot.child("min_ph").getValue(Double.class);
                Double maxPh  = snapshot.child("max_ph").getValue(Double.class);
                Integer minTds = snapshot.child("min_tds").getValue(Integer.class);
                Integer maxTds = snapshot.child("max_tds").getValue(Integer.class);
                Double minEc  = snapshot.child("min_ec").getValue(Double.class);
                Double maxEc  = snapshot.child("max_ec").getValue(Double.class);
                Integer syncDelay = snapshot.child("sync_delay_seconds").getValue(Integer.class);

                if (minPh  != null) { int p = (int)(minPh  * 10); seekMinPh.setProgress(p);  tvMinPhVal.setText(String.format(java.util.Locale.US, "%.1f", minPh)); }
                if (maxPh  != null) { int p = (int)(maxPh  * 10); seekMaxPh.setProgress(p);  tvMaxPhVal.setText(String.format(java.util.Locale.US, "%.1f", maxPh)); }
                if (minTds != null) { seekMinTds.setProgress(minTds); tvMinTdsVal.setText(String.valueOf(minTds)); }
                if (maxTds != null) { seekMaxTds.setProgress(maxTds); tvMaxTdsVal.setText(String.valueOf(maxTds)); }
                if (minEc  != null) { seekMinEc.setProgress((int)(double)minEc); tvMinEcVal.setText(String.valueOf((int)(double)minEc)); }
                if (maxEc  != null) { seekMaxEc.setProgress((int)(double)maxEc); tvMaxEcVal.setText(String.valueOf((int)(double)maxEc)); }

                if (syncDelay != null) {
                    for (int i = 0; i < SYNC_SECONDS.length; i++) {
                        if (SYNC_SECONDS[i] == syncDelay) {
                            spinnerSyncDelay.setSelection(i);
                            selectedSyncSeconds = syncDelay;
                            break;
                        }
                    }
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.e(TAG, "Settings load error: " + error.getMessage());
            }
        };

        mSettingsRef.addListenerForSingleValueEvent(mSettingsListener);
    }

    // ── Save to Firebase ──────────────────────────────────────────────────────
    private void saveSettings() {
        // Validate min < max for each sensor
        double minPh  = seekMinPh.getProgress()  / 10.0;
        double maxPh  = seekMaxPh.getProgress()  / 10.0;
        int    minTds = seekMinTds.getProgress();
        int    maxTds = seekMaxTds.getProgress();
        double minEc  = seekMinEc.getProgress();
        double maxEc  = seekMaxEc.getProgress();

        if (minPh >= maxPh) {
            Toast.makeText(this, "Min pH must be less than Max pH.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (minTds >= maxTds) {
            Toast.makeText(this, "Min TDS must be less than Max TDS.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (minEc >= maxEc) {
            Toast.makeText(this, "Min EC must be less than Max EC.", Toast.LENGTH_SHORT).show();
            return;
        }

        String uid = FirebaseAuth.getInstance().getCurrentUser() != null
                ? FirebaseAuth.getInstance().getCurrentUser().getUid()
                : "unknown";

        Map<String, Object> settingsMap = new HashMap<>();
        settingsMap.put("min_ph",             minPh);
        settingsMap.put("max_ph",             maxPh);
        settingsMap.put("min_tds",            minTds);
        settingsMap.put("max_tds",            maxTds);
        settingsMap.put("min_ec",             minEc);
        settingsMap.put("max_ec",             maxEc);
        settingsMap.put("sync_delay_seconds", selectedSyncSeconds);
        settingsMap.put("updated_at",         System.currentTimeMillis());
        settingsMap.put("updated_by",         uid);

        String settingsPath = "water_data/" + company + "/" + site + "/" + station + "/settings";
        FirebaseDatabase.getInstance().getReference(settingsPath)
                .updateChildren(settingsMap)
                .addOnSuccessListener(aVoid -> {
                    Toast.makeText(HardwareSettingsActivity.this,
                            "Settings saved successfully.", Toast.LENGTH_SHORT).show();
                    Log.d(TAG, "Settings written to " + settingsPath);
                })
                .addOnFailureListener(e -> {
                    Toast.makeText(HardwareSettingsActivity.this,
                            "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    Log.e(TAG, "Settings write failed", e);
                });
    }

    // ── Reset to defaults ─────────────────────────────────────────────────────
    private void resetToDefaults() {
        seekMinPh.setProgress(65);   tvMinPhVal.setText("6.5");
        seekMaxPh.setProgress(85);   tvMaxPhVal.setText("8.5");
        seekMinTds.setProgress(0);   tvMinTdsVal.setText("0");
        seekMaxTds.setProgress(500); tvMaxTdsVal.setText("500");
        seekMinEc.setProgress(0);    tvMinEcVal.setText("0");
        seekMaxEc.setProgress(1500); tvMaxEcVal.setText("1500");
        spinnerSyncDelay.setSelection(0);
        selectedSyncSeconds = SYNC_SECONDS[0];
        Toast.makeText(this, "Defaults restored. Tap SAVE to apply.", Toast.LENGTH_SHORT).show();
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────
    @Override
    protected void onDestroy() {
        super.onDestroy();
        // mSettingsListener uses addListenerForSingleValueEvent — no removal needed
    }
}
