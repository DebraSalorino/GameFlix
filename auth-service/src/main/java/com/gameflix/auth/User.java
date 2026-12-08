package com.gameflix.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * One registered account, stored as one row of the MySQL table {@code users}.
 *
 * <p>Where it sits in the request flow: controller → service → repository → <b>database</b>.
 * {@link AuthService} creates a {@code User} and {@link UserRepository} saves and loads it.
 * Controllers never return this class; they return {@code dto.UserResponse} instead, so the
 * password hash can never leak into a response.
 *
 * <p>Satisfies SPEC.md section 3 (the {@code users} table) and the assignment requirements
 * "MySQL via Spring Data JPA", "password column sized for the hash (VARCHAR(255))" and
 * "email uniqueness by database constraint", plus the {@code region} column and nullable email
 * of the final build (docs/SPEC.md section 5, M-01, M-02).
 */
// @Entity: tells JPA (Java Persistence API) that this class maps to a database table.
@Entity
// @Table: names the table and declares the two unique constraints. The database itself
// enforces them, and their names let GlobalExceptionHandler tell which one was violated.
@Table(
        name = "users",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_users_username", columnNames = "username"),
                @UniqueConstraint(name = "uk_users_email", columnNames = "email")
        })
public class User {

    // @Id: this field is the primary key.
    // @GeneratedValue(IDENTITY): MySQL's AUTO_INCREMENT picks the number when the row is inserted.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // @Column: column details. VARCHAR(30) matches the 30-character maximum in the username rule.
    @Column(name = "username", nullable = false, length = 30)
    private String username;

    // 254 characters is the longest valid email address. Nullable (SPEC section 5, D-22): accounts
    // created through the legacy POST /register have no email. MySQL allows many NULLs under the
    // uk_users_email unique key, so the "one account per email" rule still holds for real emails.
    @Column(name = "email", nullable = true, length = 254)
    private String email;

    // SECURITY: holds the encoded bcrypt hash ("{bcrypt}$2a$12$...", 68 characters), never the
    // plaintext password. VARCHAR(255) leaves room; CHAR(60) would cut the hash short.
    @Column(name = "password", nullable = false, length = 255)
    private String password;

    // @Enumerated(STRING): store the enum's name ("USER"), not its position number, so reordering
    // the enum later can't silently change anyone's role. Every new account starts as USER.
    // columnDefinition VARCHAR(20): a plain text column instead of a MySQL ENUM, so a new role
    // later needs no schema change (SPEC section 11, rule E-4).
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, columnDefinition = "VARCHAR(20)")
    private Role role;

    // The account's region, "US", "EU" or "UK" (SPEC section 5, M-01). It goes into the token so
    // Catalog and Subscription can apply regional rules without calling this service.
    // columnDefinition spells out the column SPEC section 5 asks for, including the default.
    @Column(name = "region", nullable = false, columnDefinition = "VARCHAR(2) NOT NULL DEFAULT 'US'")
    private String region;

    // Lockout (docs/SPEC-R2.md section 4.2, V3__lockout.sql): failed password checks inside the
    // current window, when that window started, and until when the account is locked (null = not
    // locked). Only AuthService changes them, through the three methods near the end of this class.
    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;

    @Column(name = "failed_login_window_start")
    private Instant failedLoginWindowStart;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    // Marketing consent (docs/SPEC-R2.md section 4.5, V7__marketing_consent.sql): when it was given
    // and under which policy wording, and when it was withdrawn. Changed only through the methods
    // below; null means "never".
    @Column(name = "marketing_consent_at")
    private Instant marketingConsentAt;

    @Column(name = "marketing_consent_policy_version", length = 20)
    private String marketingConsentPolicyVersion;

    @Column(name = "marketing_consent_withdrawn_at")
    private Instant marketingConsentWithdrawnAt;

    // Account deletion (docs/SPEC-R2.md section 4.6, V10__account_deletion.sql): ACTIVE, waiting
    // to be deleted (PENDING_DELETION, recoverable for 14 days), or ANONYMIZED. Stored as text.
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AccountStatus status = AccountStatus.ACTIVE;

    // When the deletion was requested, and the SHA-256 of the recovery code; null otherwise.
    @Column(name = "deletion_requested_at")
    private Instant deletionRequestedAt;

    @Column(name = "recovery_code_hash", length = 64)
    private String recoveryCodeHash;

    // @Version: optimistic locking (run 05 review, V4__users_version.sql). Hibernate adds 1 on every
    // update and refuses to save a copy of the row that is older than the database's, so parallel
    // logins cannot overwrite each other's failure count or erase a lock.
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    // When the account was created, in UTC. updatable = false: never changed after the insert.
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Empty constructor that JPA requires so it can build a {@code User} when loading a row.
     * {@code protected} so application code uses the constructor below instead.
     */
    protected User() {
    }

    /**
     * Creates a new, not-yet-saved account. The id and createdAt are filled in when it is saved.
     *
     * @param username     the validated username
     * @param email        the email, already trimmed and lower-cased, or null for a legacy account
     * @param passwordHash the encoded password hash (never the plaintext password)
     * @param region       "US", "EU" or "UK"
     * @param role         USER for every registration; ADMIN only for the seeded administrator
     */
    public User(String username, String email, String passwordHash, String region, Role role) {
        this.username = username;
        this.email = email;
        this.password = passwordHash;
        this.region = region;
        this.role = role;
    }

    /**
     * Sets {@code createdAt} just before the row is first inserted.
     * Setting it here means no caller can forget it or supply a wrong value.
     */
    // @PrePersist: JPA calls this method automatically right before the INSERT.
    @PrePersist
    void onCreate() {
        // Instant is always UTC, which matches serverTimezone=UTC in the JDBC URL.
        // Cut the time down to microseconds: MySQL's DATETIME(6) column only stores 6 decimal
        // places, while Instant.now() can carry nanoseconds. Without this, the register response
        // (built from this object) and /api/users/me (read back from the database) would show
        // slightly different createdAt values for the same account.
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** @return the database id, or null before the user is saved */
    public Long getId() {
        return id;
    }

    /** @return the username */
    public String getUsername() {
        return username;
    }

    /** @return the normalized (trimmed, lower-case) email, or null for a legacy account */
    public String getEmail() {
        return email;
    }

    /** @return the encoded password hash; used only by AuthService to check a login */
    public String getPassword() {
        return password;
    }

    /** @return the account's role */
    public Role getRole() {
        return role;
    }

    /** @return the account's region code: "US", "EU" or "UK" */
    public String getRegion() {
        return region;
    }

    /** @return failed password checks in the current window (0 when there is none) */
    public int getFailedLoginCount() {
        return failedLoginCount;
    }

    /** @return when the current failure window started, or null */
    public Instant getFailedLoginWindowStart() {
        return failedLoginWindowStart;
    }

    /** @return until when the account is locked (a past time means the lock is over), or null if it never was */
    public Instant getLockedUntil() {
        return lockedUntil;
    }

    /**
     * Records one more failed password check in the current window (AuthService decides when a
     * new window starts; docs/SPEC-R2.md section 4.2).
     *
     * @param windowStart the window this failure belongs to
     * @param count       the failure count including this one
     */
    public void recordFailedLogin(Instant windowStart, int count) {
        this.failedLoginWindowStart = windowStart;
        this.failedLoginCount = count;
    }

    /**
     * Locks the account and starts counting again from zero (docs/SPEC-R2.md section 4.2).
     *
     * @param until the moment the lock ends
     */
    public void lockUntil(Instant until) {
        this.lockedUntil = until;
        this.failedLoginCount = 0;
        this.failedLoginWindowStart = null;
    }

    /**
     * Ends a lock now and forgets earlier failures: an administrator's unlock (docs/SPEC-R2.md
     * section 4.7).
     */
    public void unlock() {
        this.lockedUntil = null;
        this.failedLoginCount = 0;
        this.failedLoginWindowStart = null;
    }

    /**
     * Changes the account's region; tokens issued from now on carry it (docs/SPEC-R2.md section 4.7).
     *
     * @param region US, EU or UK (checked by the request)
     */
    public void changeRegion(String region) {
        this.region = region;
    }

    /** Forgets earlier failures after a successful login (docs/SPEC-R2.md section 4.2). */
    public void clearFailedLogins() {
        this.failedLoginCount = 0;
        this.failedLoginWindowStart = null;
    }

    /** @return when marketing consent was last given, or null */
    public Instant getMarketingConsentAt() {
        return marketingConsentAt;
    }

    /** @return the policy version consent was given under, or null */
    public String getMarketingConsentPolicyVersion() {
        return marketingConsentPolicyVersion;
    }

    /** @return when consent was withdrawn, or null */
    public Instant getMarketingConsentWithdrawnAt() {
        return marketingConsentWithdrawnAt;
    }

    /**
     * Whether the user currently agrees to marketing (docs/SPEC-R2.md section 4.5).
     *
     * @return true when consent was given and not withdrawn since
     */
    public boolean hasMarketingConsent() {
        return marketingConsentAt != null && marketingConsentWithdrawnAt == null;
    }

    /**
     * Records that the user agreed to marketing; clears an earlier withdrawal.
     *
     * @param when          the moment of agreement
     * @param policyVersion the wording agreed to, for example "2026-12"
     */
    public void grantMarketingConsent(Instant when, String policyVersion) {
        this.marketingConsentAt = when;
        this.marketingConsentPolicyVersion = policyVersion;
        this.marketingConsentWithdrawnAt = null;
    }

    /**
     * Records that the user withdrew marketing consent; the time of the earlier agreement is kept
     * as history (REQ-CMP-004 to 006).
     *
     * @param when the moment of withdrawal
     */
    public void withdrawMarketingConsent(Instant when) {
        this.marketingConsentWithdrawnAt = when;
    }

    /**
     * Replaces the stored password hash after a password change (docs/SPEC-R2.md section 4.3).
     *
     * @param newHash the bcrypt hash of the new password (never the password itself)
     */
    public void changePasswordHash(String newHash) {
        this.password = newHash;
    }

    /** @return when the account was created (UTC) */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return ACTIVE, PENDING_DELETION or ANONYMIZED */
    public AccountStatus getStatus() {
        return status;
    }

    /** @return when the deletion was requested, or null */
    public Instant getDeletionRequestedAt() {
        return deletionRequestedAt;
    }

    /** @return the SHA-256 hex of the recovery code, or null */
    public String getRecoveryCodeHash() {
        return recoveryCodeHash;
    }

    /**
     * Starts the deletion: the account can no longer sign in, but can be restored with the code
     * (docs/SPEC-R2.md section 4.6).
     *
     * @param when             the moment of the request
     * @param recoveryCodeHash the SHA-256 hex of the recovery code
     */
    public void requestDeletion(Instant when, String recoveryCodeHash) {
        this.status = AccountStatus.PENDING_DELETION;
        this.deletionRequestedAt = when;
        this.recoveryCodeHash = recoveryCodeHash;
    }

    /** Undoes a deletion request: the account is ACTIVE again and the code no longer works. */
    public void restore() {
        this.status = AccountStatus.ACTIVE;
        this.deletionRequestedAt = null;
        this.recoveryCodeHash = null;
    }

    /**
     * Removes everything that identifies the person (docs/SPEC-R2.md section 4.6; REQ-DAT-013).
     * The row stays, so invoices and audit rows still point at an id.
     *
     * @param unusablePasswordHash the hash of a random value nobody knows
     */
    public void anonymize(String unusablePasswordHash) {
        this.username = "deleted-" + id;
        this.email = null;
        this.password = unusablePasswordHash;
        this.marketingConsentAt = null;
        this.marketingConsentPolicyVersion = null;
        this.marketingConsentWithdrawnAt = null;
        this.failedLoginCount = 0;
        this.failedLoginWindowStart = null;
        this.lockedUntil = null;
        this.deletionRequestedAt = null;
        this.recoveryCodeHash = null;
        this.status = AccountStatus.ANONYMIZED;
    }
}
