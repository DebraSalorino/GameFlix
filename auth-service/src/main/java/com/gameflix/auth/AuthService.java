package com.gameflix.auth;

import com.gameflix.auth.dto.LegacyLoginRequest;
import com.gameflix.auth.dto.LegacyRegisterRequest;
import com.gameflix.auth.dto.LoginRequest;
import com.gameflix.auth.dto.RegisterRequest;
import com.gameflix.auth.dto.TokenResponse;
import com.gameflix.auth.dto.UserResponse;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The business rules for registering, logging in and looking up the current user.
 *
 * <p>Where it sits: controller → <b>AuthService</b> → {@link UserRepository} → database.
 * It hashes passwords, checks logins and asks {@link TokenService} for tokens.
 *
 * <p>Satisfies SPEC.md section 3 (409 comes from the database constraint, no @Transactional here)
 * and section 4 ("Password hashing": bcrypt, one matches() per login, dummy hash for unknown emails).
 * The final build adds the account region (docs/SPEC.md section 5, M-01) and the legacy register
 * and login used by {@link LegacyAuthController} (M-02). Release 2 adds account lockout to both
 * logins: ten wrong passwords in 15 minutes lock the account for 30 minutes (docs/SPEC-R2.md
 * section 4.2, D-69).
 */
// @Service: tells Spring to create one shared instance of this class and inject it where needed.
// Deliberately NOT @Transactional (SPEC.md section 3): saveAndFlush already runs in its own
// transaction, which rolls back cleanly when the insert breaks a unique constraint.
@Service
public class AuthService {

    // The marketing-consent wording users agree to (docs/SPEC-R2.md section 4.5).
    static final String MARKETING_POLICY_VERSION = "2026-12";

    // The region an account gets when none is chosen (docs/SPEC.md section 5).
    private static final String DEFAULT_REGION = "US";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;
    private final AuditService auditService;
    private final ProfileService profileService;
    private final Clock clock;

    // Lockout settings (docs/SPEC-R2.md section 4.2): this many failures inside a window of
    // windowMinutes lock the account for lockMinutes.
    private final int maxFailures;
    private final int windowMinutes;
    private final int lockMinutes;

    // A real bcrypt hash of a random value nobody knows. Used when the email is not found.
    private final String dummyPasswordHash;

    /**
     * @param userRepository  reads and writes users
     * @param passwordEncoder the bcrypt encoder from {@link SecurityConfig}
     * @param tokenService    creates login tokens
     * @param refreshTokenService uses and revokes refresh tokens (docs/SPEC-R2.md section 4.3)
     * @param auditService    records the ACCOUNT_LOCKED event (docs/SPEC-R2.md section 3.2)
     * @param profileService  creates the first profile and finds the only one at login (run 09)
     * @param clock           tells the time for the lockout window (fixed in tests)
     * @param maxFailures     failures that lock the account ({@code gameflix.lockout.max-failures}, 10)
     * @param windowMinutes   length of the counting window ({@code gameflix.lockout.window-minutes}, 15)
     * @param lockMinutes     length of the lock ({@code gameflix.lockout.minutes}, 30)
     */
    // @Value: copies a property from application.properties into the parameter.
    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, TokenService tokenService,
                       RefreshTokenService refreshTokenService, AuditService auditService,
                       ProfileService profileService, Clock clock,
                       @Value("${gameflix.lockout.max-failures}") int maxFailures,
                       @Value("${gameflix.lockout.window-minutes}") int windowMinutes,
                       @Value("${gameflix.lockout.minutes}") int lockMinutes) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokenService = refreshTokenService;
        this.auditService = auditService;
        this.profileService = profileService;
        this.clock = clock;
        this.maxFailures = maxFailures;
        this.windowMinutes = windowMinutes;
        this.lockMinutes = lockMinutes;

        // SECURITY: hash a random UUID once at startup. A login for an unknown email is checked
        // against this hash, so it costs the same bcrypt time as a wrong password for a real email.
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Creates a new account.
     *
     * @param request the validated registration data
     * @return the saved user, without the password
     * @throws org.springframework.dao.DataIntegrityViolationException if the email or username is
     *         already taken; {@link GlobalExceptionHandler} turns it into 409
     */
    public UserResponse register(RegisterRequest request) {
        requireUsableUsername(request.username());
        // Store emails in one form so "Debra@Example.com " and "debra@example.com" are the same account.
        String normalizedEmail = normalizeEmail(request.email());

        // SECURITY: store only the bcrypt hash. The password itself is used exactly as typed (never trimmed).
        String passwordHash = passwordEncoder.encode(request.password());

        // The region is optional; a missing one means US (docs/SPEC.md section 5).
        // RegisterRequest has already refused anything other than US, EU or UK.
        String region = request.region();
        if (region == null) {
            region = DEFAULT_REGION;
        }

        // Every self-registered account is an ordinary USER; ADMIN is only ever seeded (DataSeeder).
        User newUser = new User(request.username(), normalizedEmail, passwordHash, region, Role.USER);

        // Insert right away (flush) so a duplicate email or username fails here, inside the
        // repository's own transaction. We do not check "does this email exist?" first: two
        // requests could both pass that check at the same moment. The unique constraint in the
        // database is the only check that cannot be raced, so we let it decide and let the
        // exception travel to GlobalExceptionHandler.
        // Marketing consent ticked at registration (docs/SPEC-R2.md section 4.5): record when and
        // under which policy wording, before the insert.
        if (Boolean.TRUE.equals(request.marketingConsent())) {
            newUser.grantMarketingConsent(clock.instant(), MARKETING_POLICY_VERSION);
        }

        User savedUser = userRepository.saveAndFlush(newUser);

        // Every account starts with one profile, named after the username (SPEC-R2 4.4). This is a
        // second, separate insert (no @Transactional here, SPEC.md section 3); see KNOWN_LIMITATIONS.
        profileService.createDefault(savedUser);

        // Audit the consent once the account has its id (docs/SPEC-R2.md section 3.2).
        if (savedUser.hasMarketingConsent()) {
            auditService.record(new AuditActor(savedUser.getId(), savedUser.getRole().name()), "CONSENT_GRANTED",
                    "USER", String.valueOf(savedUser.getId()), AuditOutcome.SUCCESS, null,
                    Map.of("policyVersion", MARKETING_POLICY_VERSION));
        }

        // A new account has no profile selected yet and exactly one profile.
        return UserResponse.from(savedUser, null, 1);
    }

    /**
     * Checks an email and password and, if they match, issues a token.
     *
     * @param request the login data
     * @return the signed token and its lifetime
     * @throws InvalidCredentialsException if the email is unknown or the password is wrong (→ 401)
     */
    public TokenResponse login(LoginRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        // Optional: a box that either holds a User or is empty. It makes "no account with this
        // email" an explicit case we must handle, instead of a null that could crash later.
        Optional<User> foundUser = userRepository.findByEmail(normalizedEmail);

        // SECURITY: run exactly one bcrypt check whether or not the email exists. If we returned
        // early for an unknown email, that response would be measurably faster, and an attacker
        // could use the timing to find out which emails are registered.
        if (foundUser.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            throw new InvalidCredentialsException();
        }

        // get() takes the User out of the box; safe here because we just checked it is not empty.
        User user = foundUser.get();

        // SECURITY: one password check that also applies the lockout rules; any failure, including
        // a locked account, is the same exception (and so the same 401 message) as an unknown email.
        checkPasswordWithLockout(user, request.password());

        // With exactly one profile there is nothing to choose: the token carries it (REQ-ACC-040).
        // With several, the user picks one afterwards (POST .../profiles/{id}/select).
        Long onlyProfileId = profileService.singleProfileId(user.getId());
        if (onlyProfileId != null) {
            return tokenService.createToken(user, null, onlyProfileId);
        }
        return tokenService.createToken(user);
    }

    /**
     * Usernames starting with "deleted-" are kept for anonymized accounts ("deleted-12", run 24):
     * a user holding "deleted-12" would make account 12's anonymization fail on the unique
     * username (run 24 review). Any letter case is refused, as the column ignores case.
     *
     * @param username the requested username
     * @throws RequestRefusedException 400 "That username is not available"
     */
    private static void requireUsableUsername(String username) {
        if (username != null && username.toLowerCase(Locale.ROOT).startsWith("deleted-")) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "That username is not available");
        }
    }

    /**
     * Creates an account through the legacy {@code POST /register} (docs/SPEC.md section 5, M-02).
     * The account has no email, region US and role USER; the password is hashed exactly as in
     * {@link #register}.
     *
     * @param request the validated username and password
     * @throws org.springframework.dao.DataIntegrityViolationException if the username is already
     *         taken in any letter case; {@link GlobalExceptionHandler} turns it into
     *         409 "Username already exists"
     */
    public void legacyRegister(LegacyRegisterRequest request) {
        requireUsableUsername(request.username());
        // SECURITY: store only the bcrypt hash, as the main registration does.
        String passwordHash = passwordEncoder.encode(request.password());

        // No email (null): the legacy contract has none (D-22). Region US is the default.
        User newUser = new User(request.username(), null, passwordHash, DEFAULT_REGION, Role.USER);

        // As in register(): no "does this username exist?" check first. The uk_users_username
        // constraint decides, and it ignores letter case because of the column's collation.
        User savedUser = userRepository.saveAndFlush(newUser);

        // The legacy contract also creates the first profile (SPEC-R2 4.4: "both contracts").
        profileService.createDefault(savedUser);
    }

    /**
     * Checks a username and password for the legacy {@code POST /login} (docs/SPEC.md section 5,
     * M-02). No token is issued; the caller only learns whether the pair is right.
     *
     * @param request the username and password, possibly missing (the legacy contract answers 401
     *                for anything that is not a matching pair)
     * @throws InvalidCredentialsException for every failure (→ 401 "Invalid username or password")
     */
    public void legacyLogin(LegacyLoginRequest request) {
        String username = request.username();
        String password = request.password();

        // A missing password still costs one bcrypt check, so every failure takes the same time.
        // An empty string is used in its place because matches() refuses null.
        if (password == null) {
            password = "";
        }

        // Look the account up only when a username was sent.
        Optional<User> foundUser = Optional.empty();
        if (username != null && !username.isBlank()) {
            foundUser = userRepository.findByUsername(username);
        }

        // SECURITY: exactly one password comparison whether or not the username exists, against
        // the dummy hash when it does not, so timing does not reveal which usernames exist.
        if (foundUser.isEmpty()) {
            passwordEncoder.matches(password, dummyPasswordHash);
            throw new InvalidCredentialsException();
        }

        // The same password check and lockout rules as the main login (docs/SPEC-R2.md 4.2).
        checkPasswordWithLockout(foundUser.get(), password);
    }

    /**
     * Checks a password for an existing account and applies the lockout rules
     * (docs/SPEC-R2.md section 4.2; REQ-ACC-023, 025; D-69). Used by both {@link #login} and
     * {@link #legacyLogin}.
     *
     * <p>Rules: a locked account is refused even with the right password; the right password
     * clears earlier failures; a wrong one is counted in a window of {@code windowMinutes}, and
     * the {@code maxFailures}-th failure in one window locks the account for {@code lockMinutes}.
     *
     * @param user     the account being signed in to
     * @param password the password as typed
     * @throws InvalidCredentialsException for a wrong password or a locked account (→ the generic 401)
     */
    private void checkPasswordWithLockout(User user, String password) {
        Instant now = clock.instant();

        // SECURITY: exactly one bcrypt comparison, always, also while the account is locked, so the
        // expensive step costs the same on every path. (A wrong password on an unlocked account
        // also writes the failure count, a small difference recorded in KNOWN_LIMITATIONS.md.)
        boolean passwordMatches = passwordEncoder.matches(password, user.getPassword());

        // SECURITY: an account waiting for deletion or anonymized cannot sign in (docs/SPEC-R2.md
        // section 4.6), with the same generic failure, after the same one bcrypt check. Its
        // attempts are not counted.
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new InvalidCredentialsException();
        }

        // Locked: refuse, even with the right password. Attempts during the lock are not counted.
        boolean locked = user.getLockedUntil() != null && user.getLockedUntil().isAfter(now);
        if (locked) {
            // SECURITY: the same generic failure as a wrong password (D-69: no "423 Locked", which
            // would tell an attacker the account exists).
            throw new InvalidCredentialsException();
        }

        // Right password: forget earlier failures (save only if there was something to forget).
        if (passwordMatches) {
            if (user.getFailedLoginCount() > 0 || user.getFailedLoginWindowStart() != null) {
                user.clearFailedLogins();
                try {
                    userRepository.save(user);
                } catch (OptimisticLockingFailureException changedMeanwhile) {
                    // A parallel login changed the row first; this login still succeeds, and the
                    // next successful login clears the count.
                }
            }
            return;
        }

        // Wrong password: count it, retrying if a parallel login saved the row first.
        recordFailure(user, now);
        throw new InvalidCredentialsException();
    }

    /**
     * Counts one failed password check, locking the account at {@code maxFailures}
     * (docs/SPEC-R2.md section 4.2). If a parallel login saved the same account in between, the
     * save is refused by optimistic locking ({@code User.version}); the account is then read again
     * and the failure applied to the fresh copy, so every checked guess is counted and a lock is
     * never overwritten (run 05 review).
     *
     * @param user the account as it was read for this login
     * @param now  the moment of this attempt
     */
    private void recordFailure(User user, Instant now) {
        User current = user;
        for (int attempt = 1; attempt <= 3; attempt++) {
            // A lock set by a parallel login in the meantime: nothing more to count.
            if (current.getLockedUntil() != null && current.getLockedUntil().isAfter(now)) {
                return;
            }

            // New window if there is none or the last one is over, otherwise count on.
            Instant windowStart = current.getFailedLoginWindowStart();
            int count = current.getFailedLoginCount() + 1;
            boolean windowOver = windowStart == null
                    || windowStart.plus(Duration.ofMinutes(windowMinutes)).isBefore(now);
            if (windowOver) {
                windowStart = now;
                count = 1;
            }
            current.recordFailedLogin(windowStart, count);

            // The maxFailures-th failure inside one window locks the account.
            Instant lockedUntil = null;
            if (count >= maxFailures) {
                lockedUntil = now.plus(Duration.ofMinutes(lockMinutes));
                current.lockUntil(lockedUntil);
            }

            try {
                userRepository.save(current);
            } catch (OptimisticLockingFailureException changedMeanwhile) {
                // Someone saved this account first: read it again and apply the failure to that.
                Optional<User> reloaded = userRepository.findById(user.getId());
                if (reloaded.isEmpty()) {
                    return;
                }
                current = reloaded.get();
                continue;
            }

            // Audit the lock only once it is really stored.
            if (lockedUntil != null) {
                Map<String, Object> after = new LinkedHashMap<>();
                after.put("lockedUntil", lockedUntil.toString());
                auditService.record(AuditActor.system(), "ACCOUNT_LOCKED", "USER", String.valueOf(current.getId()),
                        AuditOutcome.SUCCESS, null, after);
            }
            return;
        }
    }

    /**
     * Exchanges a refresh token for a new access token and a new refresh token in the same family
     * (docs/SPEC-R2.md section 4.3; REQ-SEC-003 to 005).
     *
     * @param rawRefreshToken the refresh token the client sent
     * @return the new tokens
     * @throws RefreshRejectedException if the token cannot be used (→ 401 "Please sign in again")
     */
    public TokenResponse refresh(String rawRefreshToken) {
        // Use the token once (a reused token revokes its family inside consume).
        RefreshToken used = refreshTokenService.consume(rawRefreshToken);

        // The account must still exist and be in use (not waiting for deletion or anonymized).
        Optional<User> foundUser = userRepository.findById(used.getUserId());
        if (foundUser.isEmpty() || foundUser.get().getStatus() != AccountStatus.ACTIVE) {
            throw new RefreshRejectedException();
        }

        // New tokens in the same sign-in family, keeping the selected profile.
        return tokenService.createToken(foundUser.get(), used.getFamilyId(), used.getSelectedProfileId());
    }

    /**
     * Signs out: revokes the refresh token's whole family. An unknown token changes nothing
     * (docs/SPEC-R2.md section 4.3).
     *
     * @param rawRefreshToken the refresh token the client sent, or null
     */
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeFamily(rawRefreshToken);
    }

    /**
     * Loads the account whose id is in a verified token.
     *
     * @param userId            the id from the token's {@code sub} claim
     * @param selectedProfileId the token's {@code profileId} claim, or null (run 09)
     * @return the user, or an empty Optional if the account no longer exists
     */
    public Optional<UserResponse> findUserById(Long userId, Long selectedProfileId) {
        Optional<User> foundUser = userRepository.findById(userId);
        if (foundUser.isEmpty()) {
            return Optional.empty();
        }
        long profileCount = profileService.countProfiles(userId);
        return Optional.of(UserResponse.from(foundUser.get(), selectedProfileId, profileCount));
    }

    /**
     * Puts an email into the one form we store and search by.
     *
     * @param email the email as the client sent it
     * @return the email without surrounding spaces, in lower case
     */
    private String normalizeEmail(String email) {
        // Locale.ROOT: lower-case the same way on every computer (some languages change letters
        // differently, for example the Turkish dotless i).
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
