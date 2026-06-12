package com.example.application.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.application.LoginActivity;
import com.example.application.R;
import com.example.application.model.UserProfile;
import com.example.application.ui.dashboard.DashboardActivity;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HierarchySelectionActivity — cascading 3-level station selection gateway.
 *
 * Displays three dependent Spinners: Company → Site → Station.
 * Selecting a company re-populates the site spinner with that company's
 * available sites. Station options are the same for all sites.
 *
 * On "ACCESS DASHBOARD", packs the three selections as Intent extras and
 * launches DashboardActivity.
 */
public class HierarchySelectionActivity extends AppCompatActivity {

    private static final String TAG = "HierarchySelection";

    // ── Intent extra keys (also used by DashboardActivity) ──────────────────
    public static final String SOCIETY_KEY = "SOCIETY_KEY";
    public static final String SITE_KEY    = "SITE_KEY";
    public static final String STATION_KEY = "STATION_KEY";

    // ── Corporate topology ────────────────────────────────────────────────────
    /** Maps company name → array of site display labels */
    private static final Map<String, String[]> TOPOLOGY = new LinkedHashMap<>();

    static {
        TOPOLOGY.put(UserProfile.COMPANY_SAGEMCOM, new String[]{
                "Sagemcom Kram", "Sagemcom Ben Arous", "Sagemcom Zahra"
        });
        TOPOLOGY.put(UserProfile.COMPANY_NESTLE, new String[]{
                "Nestle Ain Zaghouane", "Nestle Megrine"
        });
        TOPOLOGY.put(UserProfile.COMPANY_SAID, new String[]{
                "Said Marsa", "Said Megrine", "Said Sousse"
        });
    }

    /** Station display labels */
    private static final String[] STATIONS = {"Station 1", "Station 2"};

    /**
     * Converts a display label (which may contain spaces) to a valid Firebase RTDB key.
     * Firebase paths cannot contain: . $ # [ ] /  — spaces are also replaced with underscores.
     */
    private static String toFirebaseKey(String label) {
        return label == null ? "" : label.replace(" ", "_");
    }

    // ── Views ─────────────────────────────────────────────────────────────────
    private Spinner  spinnerSite;
    private Spinner  spinnerStation;
    private TextView tvSelectedPath;
    private Button   btnAccessDashboard;

    // ── State ─────────────────────────────────────────────────────────────────
    private String selectedCompany = "";
    private String selectedSite    = "";
    private String selectedStation = "";

    // ── Firebase ─────────────────────────────────────────────────────────────
    private FirebaseAuth mAuth;

    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hierarchy_selection);

        mAuth = FirebaseAuth.getInstance();

        // Guard: no authenticated user
        FirebaseUser user = mAuth.getCurrentUser();
        if (user == null) {
            goToLogin();
            return;
        }

        // Guard: check the user is still approved in the database
        verifyApprovalStatus(user.getUid());

        bindViews();
        // The company is automatically selected via verifyApprovalStatus
        setupStationSpinner();
        setupAccessButton();
    }

    // ── Approval guard (re-verify on every visit) ─────────────────────────────
    private void verifyApprovalStatus(String uid) {
        FirebaseDatabase.getInstance()
                .getReference("users")
                .child(uid)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        UserProfile profile = snapshot.getValue(UserProfile.class);
                        if (profile == null || UserProfile.STATUS_PENDING.equals(profile.getStatus())) {
                            Log.w(TAG, "User is pending — redirecting to PendingApprovalActivity");
                            goToPending();
                        } else {
                            selectedCompany = profile.getCompany();
                            // Self-healing migration for old accounts
                            if (selectedCompany == null || selectedCompany.isEmpty()) {
                                selectedCompany = UserProfile.COMPANY_SAGEMCOM;
                                FirebaseDatabase.getInstance().getReference("users")
                                        .child(uid).child("company").setValue(selectedCompany);
                            }
                            populateSiteSpinner(selectedCompany);
                            updatePathDisplay();
                            
                            // Start the real-time background monitor
                            Intent serviceIntent = new Intent(HierarchySelectionActivity.this, com.example.application.RealTimeAlertService.class);
                            serviceIntent.putExtra("company", selectedCompany);
                            try {
                                startService(serviceIntent);
                            } catch (Exception e) {
                                Log.w(TAG, "Could not start RealTimeAlertService", e);
                            }
                        }
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        Log.e(TAG, "Status check failed: " + error.getMessage());
                        Toast.makeText(HierarchySelectionActivity.this,
                                "Could not load your profile. Check your connection.",
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    // ── View binding ─────────────────────────────────────────────────────────
    private void bindViews() {
        spinnerSite        = findViewById(R.id.spinnerSite);
        spinnerStation     = findViewById(R.id.spinnerStation);
        tvSelectedPath     = findViewById(R.id.tvSelectedPath);
        btnAccessDashboard = findViewById(R.id.btnAccessDashboard);

        // Logout option
        TextView tvLogout = findViewById(R.id.tvLogout);
        if (tvLogout != null) {
            tvLogout.setOnClickListener(v -> {
                mAuth.signOut();
                goToLogin();
            });
        }
    }

    // ── Site Spinner ─────────────────────────────────────────────────────────
    private void populateSiteSpinner(String company) {
        String[] sites = TOPOLOGY.getOrDefault(company, new String[]{});
        ArrayAdapter<String> siteAdapter = new ArrayAdapter<>(
                this, R.layout.spinner_item_scada, android.R.id.text1, sites);
        siteAdapter.setDropDownViewResource(R.layout.spinner_dropdown_scada);
        spinnerSite.setAdapter(siteAdapter);

        spinnerSite.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                selectedSite = sites[pos];
                updatePathDisplay();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        if (sites.length > 0) {
            selectedSite = sites[0];
        }
        updatePathDisplay();
    }

    // ── Station Spinner (static for all companies/sites) ────────────────────
    private void setupStationSpinner() {
        ArrayAdapter<String> stationAdapter = new ArrayAdapter<>(
                this, R.layout.spinner_item_scada, android.R.id.text1, STATIONS);
        stationAdapter.setDropDownViewResource(R.layout.spinner_dropdown_scada);
        spinnerStation.setAdapter(stationAdapter);

        spinnerStation.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                selectedStation = STATIONS[pos];
                updatePathDisplay();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        if (STATIONS.length > 0) {
            selectedStation = STATIONS[0];
        }
    }

    // ── Path display ──────────────────────────────────────────────────────────
    private void updatePathDisplay() {
        String company = (selectedCompany == null || selectedCompany.isEmpty()) ? "--" : selectedCompany;
        String site    = (selectedSite == null || selectedSite.isEmpty())       ? "--" : selectedSite;
        String station = (selectedStation == null || selectedStation.isEmpty()) ? "--" : selectedStation;
        tvSelectedPath.setText(company + "  /  " + site + "  /  " + station);
    }

    // ── Access button ─────────────────────────────────────────────────────────
    private void setupAccessButton() {
        btnAccessDashboard.setOnClickListener(v -> {
            // Capture the current selections at click time
            Object siteObj    = spinnerSite.getSelectedItem();
            Object stationObj = spinnerStation.getSelectedItem();

            if (selectedCompany == null || selectedCompany.isEmpty() || siteObj == null || stationObj == null) {
                Toast.makeText(this, "Please select all options first.", Toast.LENGTH_SHORT).show();
                return;
            }

            // Use Firebase-safe keys (spaces → underscores) for DB path;
            // the raw display strings are preserved for display purposes only.
            String company    = selectedCompany;
            String site       = siteObj.toString();
            String station    = stationObj.toString();
            String siteKey    = toFirebaseKey(site);
            String stationKey = toFirebaseKey(station);

            Intent intent = new Intent(HierarchySelectionActivity.this,
                    DashboardActivity.class);
            intent.putExtra(SOCIETY_KEY, company);
            intent.putExtra(SITE_KEY,    siteKey);
            intent.putExtra(STATION_KEY, stationKey);
            // Pass display labels separately so Dashboard can show them nicely
            intent.putExtra("SITE_LABEL",    site);
            intent.putExtra("STATION_LABEL", station);
            startActivity(intent);
            // Do NOT finish() — user can press back to switch stations
        });
    }

    // ── Navigation helpers ────────────────────────────────────────────────────
    private void goToLogin() {
        Intent intent = new Intent(HierarchySelectionActivity.this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void goToPending() {
        Intent intent = new Intent(HierarchySelectionActivity.this,
                PendingApprovalActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
