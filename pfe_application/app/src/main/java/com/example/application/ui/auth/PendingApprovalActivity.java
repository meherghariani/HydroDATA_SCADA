package com.example.application.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.application.LoginActivity;
import com.example.application.R;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

/**
 * PendingApprovalActivity — a locked holding screen shown to users whose
 * registration is awaiting administrator vetting.
 *
 * Attaches a real-time Firebase ValueEventListener to /users/{uid}/status.
 * The moment the value changes to "approved", the user is automatically
 * redirected to HierarchySelectionActivity with no manual action required.
 */
public class PendingApprovalActivity extends AppCompatActivity {

    private static final String TAG = "PendingApprovalActivity";

    // ── Firebase ─────────────────────────────────────────────────────────────
    private FirebaseAuth      mAuth;
    private DatabaseReference mUserStatusRef;
    private ValueEventListener mStatusListener;

    // ── Views ─────────────────────────────────────────────────────────────────
    private Button   btnLogout;
    private TextView tvStatusDetail;

    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pending_approval);

        mAuth = FirebaseAuth.getInstance();

        // Guard: if no authenticated user, bounce back to login
        FirebaseUser currentUser = mAuth.getCurrentUser();
        if (currentUser == null) {
            goToLogin();
            return;
        }

        bindViews(currentUser.getEmail());
        setupLogoutButton();
        attachStatusListener(currentUser.getUid());
    }

    // ── View binding ─────────────────────────────────────────────────────────
    private void bindViews(String email) {
        btnLogout      = findViewById(R.id.btnLogout);
        tvStatusDetail = findViewById(R.id.tvStatusDetail);

        if (tvStatusDetail != null && email != null) {
            tvStatusDetail.setText("Registered as: " + email);
        }
    }

    // ── Logout button ─────────────────────────────────────────────────────────
    private void setupLogoutButton() {
        btnLogout.setOnClickListener(v -> {
            mAuth.signOut();
            goToLogin();
        });
    }

    /**
     * Attaches a persistent ValueEventListener to /users/{uid}/status.
     * When status becomes "approved", navigates to HierarchySelectionActivity.
     */
    private void attachStatusListener(String uid) {
        mUserStatusRef = FirebaseDatabase.getInstance()
                .getReference("users")
                .child(uid)
                .child("status");

        mStatusListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    Log.w(TAG, "User status node does not exist for uid: " + uid);
                    return;
                }

                String status = snapshot.getValue(String.class);
                Log.d(TAG, "Status update received: " + status);

                if ("approved".equals(status)) {
                    Toast.makeText(PendingApprovalActivity.this,
                            "Access granted! Welcome to HYDRO-DATA.",
                            Toast.LENGTH_SHORT).show();
                    goToHierarchy();
                }
                // "pending" or any other value: stay on this screen
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Log.e(TAG, "Status listener cancelled: " + error.getMessage());
                Toast.makeText(PendingApprovalActivity.this,
                        "Connection error. Please check your network.",
                        Toast.LENGTH_SHORT).show();
            }
        };

        mUserStatusRef.addValueEventListener(mStatusListener);
    }

    // ── Navigation ────────────────────────────────────────────────────────────
    private void goToHierarchy() {
        Intent intent = new Intent(PendingApprovalActivity.this, HierarchySelectionActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void goToLogin() {
        Intent intent = new Intent(PendingApprovalActivity.this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    // ── Lifecycle cleanup ─────────────────────────────────────────────────────
    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Detach the listener to prevent memory leaks
        if (mUserStatusRef != null && mStatusListener != null) {
            mUserStatusRef.removeEventListener(mStatusListener);
        }
    }
}
