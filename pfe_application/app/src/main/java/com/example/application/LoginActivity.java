package com.example.application;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.application.model.UserProfile;
import com.example.application.ui.auth.ForgotPasswordActivity;
import com.example.application.ui.auth.HierarchySelectionActivity;
import com.example.application.ui.auth.PendingApprovalActivity;
import com.example.application.ui.auth.SignUpActivity;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;

/**
 * LoginActivity — entry point of the HYDRO-DATA app.
 *
 * After a successful Firebase sign-in, reads the user's /users/{uid}/status
 * node to determine the correct destination:
 *   - "pending"  → PendingApprovalActivity (locked holding screen)
 *   - "approved" → HierarchySelectionActivity (station gateway)
 *
 * If no status node exists yet (legacy accounts), falls back to hierarchy.
 */
public class LoginActivity extends AppCompatActivity {

    private static final String TAG = "LoginActivity";

    // ── Views ─────────────────────────────────────────────────────────────────
    private EditText   etEmail;
    private EditText   etPassword;
    private Button     btnLogin;
    private TextView   tvForgotPassword;
    private TextView   tvRegister;
    private ProgressBar progressBar;

    // ── Firebase ─────────────────────────────────────────────────────────────
    private FirebaseAuth mAuth;

    // ────────────────────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        mAuth = FirebaseAuth.getInstance();

        // If a session already exists, route immediately to workspace
        FirebaseUser existingUser = mAuth.getCurrentUser();
        if (existingUser != null && existingUser.isEmailVerified()) {
            goToHierarchy();
            return;
        } else if (existingUser != null) {
            mAuth.signOut();
        }

        bindViews();
        setupClickListeners();
    }

    // ── View binding ─────────────────────────────────────────────────────────
    private void bindViews() {
        etEmail           = findViewById(R.id.emailEditText);
        etPassword        = findViewById(R.id.passwordEditText);
        btnLogin          = findViewById(R.id.loginButton);
        tvForgotPassword  = findViewById(R.id.tvForgotPassword);
        tvRegister        = findViewById(R.id.tvRegister);
        progressBar       = findViewById(R.id.progressBarLogin);
    }



    // ── Click listeners ───────────────────────────────────────────────────────
    private void setupClickListeners() {
        tvRegister.setOnClickListener(v ->
                startActivity(new Intent(LoginActivity.this, SignUpActivity.class)));

        tvForgotPassword.setOnClickListener(v -> 
                startActivity(new Intent(LoginActivity.this, ForgotPasswordActivity.class)));

        btnLogin.setOnClickListener(v -> attemptLogin());
    }

    // ── Login pipeline ────────────────────────────────────────────────────────
    private void attemptLogin() {
        String email    = etEmail.getText().toString().trim();
        String password = etPassword.getText().toString().trim();

        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etEmail.setError(getString(R.string.error_invalid_email));
            etEmail.requestFocus();
            return;
        }
        if (password.length() < 6) {
            etPassword.setError(getString(R.string.error_password_length));
            etPassword.requestFocus();
            return;
        }
        if (!NetworkUtils.isNetworkAvailable(this)) {
            Toast.makeText(this, getString(R.string.error_no_internet), Toast.LENGTH_LONG).show();
            return;
        }

        setLoading(true);

        mAuth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener(this, authResult -> {
                    FirebaseUser user = authResult.getUser();
                    if (user != null) {
                        String userEmail = user.getEmail() != null ? user.getEmail().toLowerCase() : "";
                        boolean isSpecialAdmin = userEmail.equals("admin.nestle@hydrodata.com") ||
                                                 userEmail.equals("admin.sagemcom@hydrodata.com") ||
                                                 userEmail.equals("admin.said@hydrodata.com");

                        if (user.isEmailVerified() || isSpecialAdmin) {
                            // Check pending/approved status before routing
                            checkUserStatusAndRoute(user.getUid());
                        } else {
                            setLoading(false);
                            mAuth.signOut();
                            Toast.makeText(LoginActivity.this,
                                    "Your email is not verified yet. Please check your inbox.",
                                    Toast.LENGTH_LONG).show();
                        }
                    } else {
                        setLoading(false);
                    }
                })
                .addOnFailureListener(this, e -> {
                    setLoading(false);
                    if (e instanceof FirebaseAuthInvalidUserException) {
                        Toast.makeText(this, getString(R.string.error_user_not_found),
                                Toast.LENGTH_LONG).show();
                    } else if (e instanceof FirebaseAuthInvalidCredentialsException) {
                        Toast.makeText(this, getString(R.string.error_invalid_password),
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this,
                                getString(R.string.error_auth_failed) + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                    Log.e(TAG, "Sign-in failed", e);
                });
    }



    // ── Forgot password dialog (Migrated to separate Activity) ────────────────
    // Method removed as we now navigate to ForgotPasswordActivity

    // ── Navigation ────────────────────────────────────────────────────────────
    /**
     * Reads /users/{uid}/status from the Realtime DB and routes accordingly:
     *   "pending"  → PendingApprovalActivity
     *   "approved" → HierarchySelectionActivity
     *   (missing)  → HierarchySelectionActivity (legacy / admin accounts)
     */
    private void checkUserStatusAndRoute(String uid) {
        FirebaseDatabase.getInstance()
                .getReference("users")
                .child(uid)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        setLoading(false);
                        String status = snapshot.child("status").getValue(String.class);
                        String role = snapshot.child("role").getValue(String.class);
                        String dbCompany = snapshot.child("company").getValue(String.class);

                        String userEmail = mAuth.getCurrentUser() != null && mAuth.getCurrentUser().getEmail() != null
                                ? mAuth.getCurrentUser().getEmail().toLowerCase() : "";

                        boolean isNestle = userEmail.equals("admin.nestle@hydrodata.com");
                        boolean isSagemcom = userEmail.equals("admin.sagemcom@hydrodata.com");
                        boolean isSaid = userEmail.equals("admin.said@hydrodata.com");

                        // Self-heal hypothetical admins if they lack 'approved' status or correct company
                        if ((isNestle || isSagemcom || isSaid) && "admin".equals(role)) {
                            String targetCompany = isNestle ? "Nestle" : (isSagemcom ? "Sagemcom" : "Said");
                            if (!"approved".equals(status) || !targetCompany.equals(dbCompany)) {
                                Map<String, Object> updates = new HashMap<>();
                                updates.put("status", "approved");
                                updates.put("company", targetCompany);
                                FirebaseDatabase.getInstance().getReference("users")
                                        .child(uid).updateChildren(updates);
                                goToHierarchy();
                                return;
                            }
                        }

                        if ("pending".equals(status)) {
                            goToPending();
                        } else {
                            // "approved", null (legacy/admin) → proceed normally
                            goToHierarchy();
                        }
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        setLoading(false);
                        Log.e(TAG, "Status check failed: " + error.getMessage());
                        // Fall back to hierarchy on error to avoid locking user out
                        goToHierarchy();
                    }
                });
    }



    private void goToHierarchy() {
        Intent intent = new Intent(LoginActivity.this, HierarchySelectionActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void goToPending() {
        Intent intent = new Intent(LoginActivity.this, PendingApprovalActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }



    // ── UI helpers ────────────────────────────────────────────────────────────
    private void setLoading(boolean loading) {
        if (progressBar != null) {
            progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (btnLogin != null) btnLogin.setEnabled(!loading);
    }
}
