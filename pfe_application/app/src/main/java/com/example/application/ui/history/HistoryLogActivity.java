package com.example.application.ui.history;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.application.R;
import com.example.application.adapter.HistoryAdapter;
import com.example.application.model.TelemetryRecord;
import com.example.application.model.UserProfile;
import com.example.application.ui.auth.HierarchySelectionActivity;
import com.example.application.ui.dashboard.DashboardActivity;
import com.example.application.ui.settings.HardwareSettingsActivity;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * HistoryLogActivity — scrollable table of all logged telemetry records
 * for a specific station, read from:
 *   water_data/{company}/{site}/{station}/history
 *
 * Each child is a push-ID entry containing ph, tds, ec, and timestamp.
 * Records are sorted newest-first. A single ValueEventListener keeps the
 * list live (new records appended by the ESP32 appear in real time).
 */
public class HistoryLogActivity extends AppCompatActivity {

    private static final String TAG = "HistoryLogActivity";

    // ── Views ─────────────────────────────────────────────────────────────────
    private ImageView   btnBack;
    private TextView    tvHistoryPath;
    private ProgressBar historyProgressBar;
    private RecyclerView rvHistoryLog;
    private LinearLayout layoutEmptyHistory;
    private BottomNavigationView bottomNavView;

    // Filter Views
    private MaterialButton btnDateFilter;
    private ImageView btnClearDateFilter;
    private SwitchMaterial switchAlertsOnly;

    // ── Firebase ─────────────────────────────────────────────────────────────
    private DatabaseReference mHistoryRef;
    private ValueEventListener mHistoryListener;

    // ── Adapter & data ────────────────────────────────────────────────────────
    private HistoryAdapter historyAdapter;
    private final List<TelemetryRecord> allRecords = new ArrayList<>();
    private final List<TelemetryRecord> filteredRecords = new ArrayList<>();

    // ── Filter State ─────────────────────────────────────────────────────────
    private Long selectedDateStartMs = null;
    private Long selectedDateEndMs = null;
    private boolean isAlertsOnly = false;
    private SimpleDateFormat displayDateFormat = new SimpleDateFormat("dd MMM yyyy", Locale.US);

    // ── Thresholds (dynamically loaded) ────────────────────────────────────────
    private double minPh  = TelemetryRecord.DEFAULT_MIN_PH;
    private double maxPh  = TelemetryRecord.DEFAULT_MAX_PH;
    private int    minTds = TelemetryRecord.DEFAULT_MIN_TDS;
    private int    maxTds = TelemetryRecord.DEFAULT_MAX_TDS;
    private double minEc  = TelemetryRecord.DEFAULT_MIN_EC;
    private double maxEc  = TelemetryRecord.DEFAULT_MAX_EC;

    private DatabaseReference mSettingsRef;
    private ValueEventListener mSettingsListener;

    // ── Station context ───────────────────────────────────────────────────────
    private String company;
    private String site;
    private String station;

    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history_log);

        // Extract station path from intent (ignored for data path, just for display)
        Intent intent = getIntent();
        company = intent.getStringExtra(HierarchySelectionActivity.SOCIETY_KEY);
        site    = intent.getStringExtra(HierarchySelectionActivity.SITE_KEY);
        station = intent.getStringExtra(HierarchySelectionActivity.STATION_KEY);

        if (company == null) company = "All Companies";
        if (site == null) site = "All Sites";
        if (station == null) station = "Unified Station";

        bindViews();
        setupBottomNav();
        setupRecyclerView();
        setupFilters();
        attachSettingsListener();
        attachHistoryListener();
    }

    // ── View binding ─────────────────────────────────────────────────────────
    private void bindViews() {
        btnBack            = findViewById(R.id.btnBack);
        tvHistoryPath      = findViewById(R.id.tvHistoryPath);
        historyProgressBar = findViewById(R.id.historyProgressBar);
        rvHistoryLog       = findViewById(R.id.rvHistoryLog);
        layoutEmptyHistory = findViewById(R.id.layoutEmptyHistory);
        bottomNavView      = findViewById(R.id.bottomNavView);

        btnDateFilter      = findViewById(R.id.btnDateFilter);
        btnClearDateFilter = findViewById(R.id.btnClearDateFilter);
        switchAlertsOnly   = findViewById(R.id.switchAlertsOnly);

        tvHistoryPath.setText(company + " › " + site + " › " + station);

        btnBack.setOnClickListener(v -> finish());
    }

    // ── Bottom Navigation ───────────────────────────────────────────────────────────────────────────
    private void setupBottomNav() {
        // Highlight History as the active tab
        bottomNavView.setSelectedItemId(R.id.nav_history);

        // Apply SCADA cyan for selected, grey for unselected
        int[][] states = { new int[]{android.R.attr.state_checked}, new int[]{-android.R.attr.state_checked} };
        int[] colors  = { 0xFF00F0FF, 0xFF5A6A80 };
        ColorStateList csl = new ColorStateList(states, colors);
        bottomNavView.setItemIconTintList(csl);
        bottomNavView.setItemTextColor(csl);

        // Load role to optionally hide Settings
        FirebaseAuth auth = FirebaseAuth.getInstance();
        if (auth.getCurrentUser() != null) {
            FirebaseDatabase.getInstance().getReference("users")
                    .child(auth.getCurrentUser().getUid())
                    .child("role")
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(DataSnapshot snapshot) {
                            String role = snapshot.getValue(String.class);
                            boolean isAdmin = UserProfile.ROLE_ADMIN.equals(role) || "admin".equals(role);
                            MenuItem settingsItem = bottomNavView.getMenu().findItem(R.id.nav_settings);
                            if (settingsItem != null) settingsItem.setVisible(isAdmin);
                        }
                        @Override public void onCancelled(DatabaseError error) {}
                    });
        } else {
            MenuItem settingsItem = bottomNavView.getMenu().findItem(R.id.nav_settings);
            if (settingsItem != null) settingsItem.setVisible(false);
        }

        bottomNavView.setOnItemSelectedListener(item -> {
            int id = item.getItemId();

            if (id == R.id.nav_history) {
                // Already here
                return true;

            } else if (id == R.id.nav_dashboard) {
                // Go back to the Dashboard
                finish();
                return true;

            } else if (id == R.id.nav_settings) {
                Intent i = new Intent(HistoryLogActivity.this, HardwareSettingsActivity.class);
                i.putExtra(HierarchySelectionActivity.SOCIETY_KEY, company);
                i.putExtra(HierarchySelectionActivity.SITE_KEY,    site);
                i.putExtra(HierarchySelectionActivity.STATION_KEY, station);
                startActivity(i);
                return true;

            } else if (id == R.id.nav_switch) {
                // Finish all activities back to HierarchySelection
                Intent i = new Intent(HistoryLogActivity.this, HierarchySelectionActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
                finish();
                return true;
            }
            return false;
        });
    }


    private void setupFilters() {
        // Date Filter
        btnDateFilter.setOnClickListener(v -> {
            Calendar calendar = Calendar.getInstance();
            if (selectedDateStartMs != null) {
                calendar.setTimeInMillis(selectedDateStartMs);
            }

            DatePickerDialog datePickerDialog = new DatePickerDialog(
                    this,
                    (view, year, month, dayOfMonth) -> {
                        Calendar selectedDate = Calendar.getInstance();
                        selectedDate.set(year, month, dayOfMonth, 0, 0, 0);
                        selectedDate.set(Calendar.MILLISECOND, 0);
                        selectedDateStartMs = selectedDate.getTimeInMillis();
                        
                        selectedDate.set(year, month, dayOfMonth, 23, 59, 59);
                        selectedDate.set(Calendar.MILLISECOND, 999);
                        selectedDateEndMs = selectedDate.getTimeInMillis();

                        btnDateFilter.setText(displayDateFormat.format(new Date(selectedDateStartMs)));
                        btnClearDateFilter.setVisibility(View.VISIBLE);
                        applyFilters();
                    },
                    calendar.get(Calendar.YEAR),
                    calendar.get(Calendar.MONTH),
                    calendar.get(Calendar.DAY_OF_MONTH)
            );
            datePickerDialog.show();
        });

        // Clear Date Filter
        btnClearDateFilter.setOnClickListener(v -> {
            selectedDateStartMs = null;
            selectedDateEndMs = null;
            btnDateFilter.setText("Select Date");
            btnClearDateFilter.setVisibility(View.GONE);
            applyFilters();
        });

        // Alerts Only Toggle
        switchAlertsOnly.setOnCheckedChangeListener((buttonView, isChecked) -> {
            isAlertsOnly = isChecked;
            applyFilters();
        });
    }

    // ── RecyclerView setup ────────────────────────────────────────────────────
    private void setupRecyclerView() {
        historyAdapter = new HistoryAdapter(filteredRecords);
        rvHistoryLog.setLayoutManager(new LinearLayoutManager(this));
        rvHistoryLog.setAdapter(historyAdapter);
    }

    // ── Firebase listener ─────────────────────────────────────────────────────
    private void attachHistoryListener() {
        historyProgressBar.setVisibility(View.VISIBLE);
        layoutEmptyHistory.setVisibility(View.GONE);

        String historyPath = "water_data/" + company + "/" + site + "/" + station + "/history";
        mHistoryRef = FirebaseDatabase.getInstance().getReference(historyPath);

        // Order by timestamp ascending; the adapter sorts descending
        mHistoryListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot dataSnapshot) {
                historyProgressBar.setVisibility(View.GONE);
                allRecords.clear();

                if (dataSnapshot.exists()) {
                    for (DataSnapshot child : dataSnapshot.getChildren()) {
                        try {
                            Double  ph        = child.child("ph").getValue(Double.class);
                            Object  tdsRaw    = child.child("tds").getValue();
                            Double  ec        = child.child("ec").getValue(Double.class);
                            Long    timestamp = child.child("timestamp").getValue(Long.class);

                            // Defensive: skip incomplete records
                            if (ph == null || tdsRaw == null || timestamp == null) continue;

                            int tdsInt = ((Number) tdsRaw).intValue();
                            double ecVal = (ec != null) ? ec : 0.0;

                            allRecords.add(new TelemetryRecord(ph, tdsInt, ecVal, timestamp));
                        } catch (Exception e) {
                            Log.w(TAG, "Skipping malformed record: " + child.getKey(), e);
                        }
                    }

                    // Sort newest-first
                    Collections.sort(allRecords,
                            (a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));
                }

                applyFilters();
            }

            @Override
            public void onCancelled(DatabaseError databaseError) {
                historyProgressBar.setVisibility(View.GONE);
                Log.e(TAG, "History listener cancelled: " + databaseError.getMessage());
                Toast.makeText(HistoryLogActivity.this,
                        "Failed to load history: " + databaseError.getMessage(),
                        Toast.LENGTH_LONG).show();
                layoutEmptyHistory.setVisibility(View.VISIBLE);
                TextView tvEmptyHistory = findViewById(R.id.tvEmptyHistory);
                if (tvEmptyHistory != null) {
                    tvEmptyHistory.setText("Failed to load history data.");
                }
            }
        };

        mHistoryRef.orderByChild("timestamp").addValueEventListener(mHistoryListener);
    }

    private void attachSettingsListener() {
        String settingsPath = "water_data/" + company + "/" + site + "/" + station + "/settings";
        mSettingsRef = FirebaseDatabase.getInstance().getReference(settingsPath);
        mSettingsListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    Double sMinPh = snapshot.child("min_ph").getValue(Double.class);
                    Double sMaxPh = snapshot.child("max_ph").getValue(Double.class);
                    Integer sMinTds = snapshot.child("min_tds").getValue(Integer.class);
                    Integer sMaxTds = snapshot.child("max_tds").getValue(Integer.class);
                    Double sMinEc = snapshot.child("min_ec").getValue(Double.class);
                    Double sMaxEc = snapshot.child("max_ec").getValue(Double.class);

                    if (sMinPh != null) minPh = sMinPh;
                    if (sMaxPh != null) maxPh = sMaxPh;
                    if (sMinTds != null) minTds = sMinTds;
                    if (sMaxTds != null) maxTds = sMaxTds;
                    if (sMinEc != null) minEc = sMinEc;
                    if (sMaxEc != null) maxEc = sMaxEc;
                }
                
                historyAdapter.setThresholds(minPh, maxPh, minTds, maxTds, minEc, maxEc);
                applyFilters();
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.w(TAG, "Failed to load settings", error.toException());
            }
        };
        mSettingsRef.addValueEventListener(mSettingsListener);
    }

    private void applyFilters() {
        filteredRecords.clear();

        for (TelemetryRecord record : allRecords) {
            boolean matchesDate = true;
            boolean matchesAlert = true;

            // Date Filter Check
            if (selectedDateStartMs != null && selectedDateEndMs != null) {
                long msTime = record.getTimestamp();
                if (msTime > 0 && msTime < 100000000000L) {
                    msTime = msTime * 1000L;
                }
                if (msTime < selectedDateStartMs || msTime > selectedDateEndMs) {
                    matchesDate = false;
                }
            }

            // Alert Filter Check
            if (isAlertsOnly) {
                if (!record.isCritical(minPh, maxPh, minTds, maxTds, minEc, maxEc)) {
                    matchesAlert = false;
                }
            }

            if (matchesDate && matchesAlert) {
                filteredRecords.add(record);
            }
        }

        historyAdapter.updateData(filteredRecords);

        if (filteredRecords.isEmpty()) {
            layoutEmptyHistory.setVisibility(View.VISIBLE);
        } else {
            layoutEmptyHistory.setVisibility(View.GONE);
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────
    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mHistoryRef != null && mHistoryListener != null) {
            mHistoryRef.removeEventListener(mHistoryListener);
        }
        if (mSettingsRef != null && mSettingsListener != null) {
            mSettingsRef.removeEventListener(mSettingsListener);
        }
    }
}
