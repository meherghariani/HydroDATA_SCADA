package com.example.application.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.application.LoginActivity;
import com.example.application.R;
import com.example.application.NetworkUtils;
import com.example.application.model.UserProfile;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

import java.util.HashMap;
import java.util.Map;

/**
 * Sign-up screen for new HYDRO-DATA users.
 *
 * Flow:
 *   1. User enters Email, Password, Confirm Password and selects a Company.
 *   2. FirebaseAuth creates the account.
 *   3. A user profile node is written to /users/{uid} with status:"pending".
 *   4. A corresponding admin-review request is pushed to /admin_requests.
 *   5. User is immediately redirected to PendingApprovalActivity.
 */
public class SignUpActivity extends AppCompatActivity {

    private static final String TAG = "SignUpActivity";

    // ── View references ──────────────────────────────────────────────────────
    private EditText    etEmail;
    private EditText    etPassword;
    private EditText    etConfirmPassword;
    private android.widget.Spinner spinnerCompany;
    private TextView    tvLogin;
    private ProgressBar progressBar;
    private Button      btnSignUp;

    // ── State ────────────────────────────────────────────────────────────────
    // Removed passwordVisible flags as TextInputLayout handles it

    // ── Firebase ─────────────────────────────────────────────────────────────
    private FirebaseAuth      mAuth;
    private DatabaseReference mDatabase;



    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_signup);

        mAuth     = FirebaseAuth.getInstance();
        mDatabase = FirebaseDatabase.getInstance().getReference();

        // If already logged in redirect based on status
        if (mAuth.getCurrentUser() != null) {
            goToLogin();
            return;
        }

        bindViews();
        setupCompanySpinner();
        setupClickListeners();
    }

    private void setupCompanySpinner() {
        String[] companies = {
            UserProfile.COMPANY_SAGEMCOM,
            UserProfile.COMPANY_NESTLE,
            UserProfile.COMPANY_SAID
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, R.layout.spinner_item_scada, android.R.id.text1, companies);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_scada);
        spinnerCompany.setAdapter(adapter);
    }

    // ── View binding ─────────────────────────────────────────────────────────
    private void bindViews() {
        etEmail                  = findViewById(R.id.etEmail);
        etPassword               = findViewById(R.id.etPassword);
        etConfirmPassword        = findViewById(R.id.etConfirmPassword);
        spinnerCompany           = findViewById(R.id.spinnerCompany);
        btnSignUp                = findViewById(R.id.btnSignUp);
        tvLogin                  = findViewById(R.id.tvLogin);
        progressBar              = findViewById(R.id.progressBarSignUp);
    }





    // ── Click listeners ───────────────────────────────────────────────────────
    private void setupClickListeners() {
        tvLogin.setOnClickListener(v -> {
            startActivity(new Intent(SignUpActivity.this, LoginActivity.class));
            finish();
        });

        btnSignUp.setOnClickListener(v -> attemptRegistration());
    }

    // ── Registration pipeline ─────────────────────────────────────────────────
    private void attemptRegistration() {
        String email           = etEmail.getText().toString().trim();
        String password        = etPassword.getText().toString().trim();
        String confirmPassword = etConfirmPassword.getText().toString().trim();
        String selectedCompany = spinnerCompany.getSelectedItem().toString();

        // Input validation
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etEmail.setError("Please enter a valid email address");
            etEmail.requestFocus();
            return;
        }
        if (password.length() < 6) {
            etPassword.setError("Password must be at least 6 characters");
            etPassword.requestFocus();
            return;
        }
        if (!password.equals(confirmPassword)) {
            etConfirmPassword.setError("Passwords do not match");
            etConfirmPassword.requestFocus();
            return;
        }

        if (!NetworkUtils.isNetworkAvailable(this)) {
            Toast.makeText(this, "No internet connection. Please check your network.", Toast.LENGTH_LONG).show();
            return;
        }

        setLoading(true);

        mAuth.createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener(this, authResult -> {
                    FirebaseUser user = mAuth.getCurrentUser();
                    if (user != null) {
                        user.sendEmailVerification().addOnCompleteListener(task -> {
                            if (task.isSuccessful()) {
                                Toast.makeText(SignUpActivity.this, 
                                        "Verification email sent! Please check your inbox before logging in.", 
                                        Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(SignUpActivity.this, 
                                        "Failed to send verification email.", 
                                        Toast.LENGTH_SHORT).show();
                            }
                            writeUserProfile(user, email, selectedCompany);
                        });
                    } else {
                        setLoading(false);
                        Toast.makeText(SignUpActivity.this,
                                "Registration failed: user is null", Toast.LENGTH_LONG).show();
                    }
                })
                .addOnFailureListener(this, e -> {
                    setLoading(false);
                    if (e instanceof FirebaseAuthUserCollisionException) {
                        etEmail.setError("An account already exists with this email");
                        etEmail.requestFocus();
                    } else {
                        Toast.makeText(SignUpActivity.this,
                                "Registration failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    Log.e(TAG, "createUserWithEmailAndPassword failed", e);
                });
    }

    /**
     * Writes the new user's profile to /users/{uid} with status "pending".
     * NOTE: 'role' is intentionally omitted here — the security rules only
     * allow admins to write the role field. The admin sets role:'user' when
     * approving the account.
     */
    private void writeUserProfile(FirebaseUser user, String email, String selectedCompany) {
        String uid  = user.getUid();
        long   now  = System.currentTimeMillis();

        // Build user profile map — do NOT include 'role'; security rules
        // block non-admins from writing that child, which would fail the
        // entire updateChildren() call and prevent the request from appearing
        // in the admin dashboard.
        Map<String, Object> userProfile = new HashMap<>();
        userProfile.put("uid",       uid);
        userProfile.put("email",     email);
        userProfile.put("company",   selectedCompany);
        userProfile.put("status",    UserProfile.STATUS_PENDING);
        userProfile.put("createdAt", now);

        // Atomic multi-path write
        Map<String, Object> updates = new HashMap<>();
        updates.put("users/" + uid, userProfile);

        mDatabase.updateChildren(updates)
                .addOnSuccessListener(aVoid -> {
                    setLoading(false);
                    Log.d(TAG, "User profile written successfully — routing to pending screen");
                    // Stay signed in and show the pending approval screen immediately.
                    // The user is already authenticated; no need to send them back to login.
                    goToPending();
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    Log.e(TAG, "Failed to write user profile", e);
                    Toast.makeText(SignUpActivity.this,
                            "Profile creation failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    // Sign out since profile write failed — user is in broken state
                    mAuth.signOut();
                });
    }

    // ── Navigation ────────────────────────────────────────────────────────────
    private void goToPending() {
        Intent intent = new Intent(SignUpActivity.this, PendingApprovalActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void goToLogin() {
        startActivity(new Intent(SignUpActivity.this, LoginActivity.class));
        finish();
    }

    // ── UI helpers ────────────────────────────────────────────────────────────
    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnSignUp.setEnabled(!loading);
        etEmail.setEnabled(!loading);
        etPassword.setEnabled(!loading);
        etConfirmPassword.setEnabled(!loading);
        spinnerCompany.setEnabled(!loading);
    }
}
