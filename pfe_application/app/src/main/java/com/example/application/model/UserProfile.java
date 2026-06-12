package com.example.application.model;

/**
 * Represents a registered user's profile stored at Firebase path:
 * /users/{uid}
 *
 * Encapsulates status, company affiliation, and role for the
 * multi-tenant HYDRO-DATA access control pipeline.
 */
public class UserProfile {

    // ── Status constants ──
    public static final String STATUS_PENDING  = "pending";
    public static final String STATUS_APPROVED = "approved";

    // ── Role constants ──
    public static final String ROLE_USER  = "user";
    public static final String ROLE_ADMIN = "admin";

    // ── Company constants ──
    public static final String COMPANY_SAGEMCOM = "Sagemcom";
    public static final String COMPANY_NESTLE   = "Nestle";
    public static final String COMPANY_SAID     = "Said";

    // ── Fields ──
    private String uid;
    private String email;
    private String company;
    private String status;
    private String role;
    private long   createdAt;

    // ── No-arg constructor required by Firebase ──
    public UserProfile() {}

    // ── Full constructor ──
    public UserProfile(String uid, String email, String company,
                       String status, String role, long createdAt) {
        this.uid       = uid;
        this.email     = email;
        this.company   = company;
        this.status    = status;
        this.role      = role;
        this.createdAt = createdAt;
    }

    // ── Getters ──
    public String getUid()       { return uid; }
    public String getEmail()     { return email; }
    public String getCompany()   { return company; }
    public String getStatus()    { return status; }
    public String getRole()      { return role; }
    public long   getCreatedAt() { return createdAt; }

    // ── Setters ──
    public void setUid(String uid)           { this.uid = uid; }
    public void setEmail(String email)       { this.email = email; }
    public void setCompany(String company)   { this.company = company; }
    public void setStatus(String status)     { this.status = status; }
    public void setRole(String role)         { this.role = role; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    // ── Business Logic ──

    /** Returns true if the user is awaiting admin approval. */
    public boolean isPending() {
        return STATUS_PENDING.equals(status);
    }

    /** Returns true if the user has been approved and can access the dashboard. */
    public boolean isApproved() {
        return STATUS_APPROVED.equals(status);
    }

    /** Returns true if this user has administrator privileges. */
    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }

    @Override
    public String toString() {
        return "UserProfile{uid=" + uid + ", email=" + email
                + ", company=" + company + ", status=" + status
                + ", role=" + role + "}";
    }
}
