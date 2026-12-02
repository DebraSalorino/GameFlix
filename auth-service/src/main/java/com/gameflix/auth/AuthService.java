package com.gameflix.auth;

import com.gameflix.auth.dto.LegacyLoginRequest;
import com.gameflix.auth.dto.LegacyRegisterRequest;
import com.gameflix.auth.dto.LoginRequest;
import com.gameflix.auth.dto.RegisterRequest;
import com.gameflix.auth.dto.TokenResponse;
import com.gameflix.auth.dto.UserResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;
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
 * and login used by {@link LegacyAuthController} (M-02).
 */
// @Service: tells Spring to create one shared instance of this class and inject it where needed.
// Deliberately NOT @Transactional (SPEC.md section 3): saveAndFlush already runs in its own
// transaction, which rolls back cleanly when the insert breaks a unique constraint.
@Service
public class AuthService {

    // The region an account gets when none is chosen (docs/SPEC.md section 5).
    private static final String DEFAULT_REGION = "US";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    // A real bcrypt hash of a random value nobody knows. Used when the email is not found.
    private final String dummyPasswordHash;

    /**
     * @param userRepository  reads and writes users
     * @param passwordEncoder the bcrypt encoder from {@link SecurityConfig}
     * @param tokenService    creates login tokens
     */
    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, TokenService tokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;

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
        User savedUser = userRepository.saveAndFlush(newUser);

        return UserResponse.from(savedUser);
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
        boolean passwordMatches = passwordEncoder.matches(request.password(), user.getPassword());
        if (!passwordMatches) {
            // SECURITY: same exception (and so the same 401 message) as the unknown-email case.
            throw new InvalidCredentialsException();
        }

        return tokenService.createToken(user);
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
        // SECURITY: store only the bcrypt hash, as the main registration does.
        String passwordHash = passwordEncoder.encode(request.password());

        // No email (null): the legacy contract has none (D-22). Region US is the default.
        User newUser = new User(request.username(), null, passwordHash, DEFAULT_REGION, Role.USER);

        // As in register(): no "does this username exist?" check first. The uk_users_username
        // constraint decides, and it ignores letter case because of the column's collation.
        userRepository.saveAndFlush(newUser);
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

        boolean passwordMatches = passwordEncoder.matches(password, foundUser.get().getPassword());
        if (!passwordMatches) {
            throw new InvalidCredentialsException();
        }
    }

    /**
     * Loads the account whose id is in a verified token.
     *
     * @param userId the id from the token's {@code sub} claim
     * @return the user, or an empty Optional if the account no longer exists
     */
    public Optional<UserResponse> findUserById(Long userId) {
        Optional<User> foundUser = userRepository.findById(userId);
        if (foundUser.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(UserResponse.from(foundUser.get()));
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
