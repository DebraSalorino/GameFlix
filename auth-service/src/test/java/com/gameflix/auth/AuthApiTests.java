package com.gameflix.auth;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Optional;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The 26 automated integration tests: the 12 from the auth repository's SPEC.md section 6, plus four
 * legacy-endpoint tests, one account-lockout test (run 05-lockout), four refresh-token tests
 * (run 06-refresh-tokens) and four password-change and marketing-consent tests (run
 * 07-password-and-consent). Together they are the evidence for the
 * assignment's six required cases (successful registration, duplicate email, successful login,
 * wrong password, /me with a valid token, /me with a tampered token) plus the hashed-password,
 * expired-token and CORS checks. The final build adds the account region to several of them and
 * four tests of the legacy {@code POST /register} and {@code POST /login} (docs/SPEC.md section 5).
 *
 * <p>Where it sits: these tests start the whole application (controllers, services, Spring
 * Security, JPA) against the real MySQL database {@code auth_test}, and send HTTP requests through
 * MockMvc, a fake HTTP client that calls the app without opening a network port. Every request
 * uses {@code .andDo(print())} so the status and body appear in the test log for screenshots.
 *
 * <p>Requires: MySQL running locally with the {@code auth_test} database, and
 * {@code application-local.properties} (MYSQL_USER, MYSQL_PASSWORD, JWT_SECRET) in the project root.
 */
// @SpringBootTest: start the full application, exactly as ./mvnw spring-boot:run would.
@SpringBootTest
// @AutoConfigureMockMvc: create a MockMvc object that sends requests through the real security filters.
@AutoConfigureMockMvc
// @ActiveProfiles("test"): also load application-test.properties (the auth_test database, whose
// tables Flyway creates exactly as in the real schema; each test empties users first).
@ActiveProfiles("test")
class AuthApiTests {

    // The same sample account used in SPEC.md section 2.
    private static final String USERNAME = "debra_s";
    private static final String EMAIL = "debra@example.com";
    private static final String PASSWORD = "correct-horse-battery";

    private final MockMvc mockMvc;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final ProfileRepository profileRepository;
    private final DataExportRepository dataExportRepository;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    /**
     * Receives the objects the tests need from the running application.
     *
     * @param mockMvc        sends fake HTTP requests to the app
     * @param userRepository used to clear the table and to read the stored hash directly
     * @param refreshTokenRepository used to clear refresh tokens first (they reference users; run 06)
     * @param profileRepository used to clear profiles before users (they reference users; run 09)
     * @param dataExportRepository used to clear data exports before users (they reference users; run 23)
     * @param jwtEncoder     the app's own token signer (used to mint an already-expired token)
     * @param jwtDecoder     the app's own token checker (used to read a token's claims)
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    AuthApiTests(MockMvc mockMvc, UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                 ProfileRepository profileRepository, DataExportRepository dataExportRepository, JwtEncoder jwtEncoder, JwtDecoder jwtDecoder) {
        this.mockMvc = mockMvc;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.profileRepository = profileRepository;
        this.dataExportRepository = dataExportRepository;
        this.jwtEncoder = jwtEncoder;
        this.jwtDecoder = jwtDecoder;
    }

    /**
     * Empties the users table so every test starts from the same clean state. Since run
     * 06-refresh-tokens the refresh_token rows go first, because each one points at a user.
     */
    // @BeforeEach: JUnit runs this method before every single test.
    @BeforeEach
    void clearUsers() {
        refreshTokenRepository.deleteAll();
        profileRepository.deleteAll();
        dataExportRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ------------------------------------------------------------------ register

    /**
     * Required case 1: successful registration.
     * Sends POST /api/auth/register with a valid username, email, password and region "EU".
     * Expects 201 and the user JSON (id, username, email, role USER, region EU, createdAt) with no
     * password field.
     */
    // @Test: JUnit runs this method as one test. "throws Exception": MockMvc's methods can throw
    // checked exceptions; letting them escape simply makes the test fail with the error shown.
    // jsonPath("$.id"): "$" is the top of the JSON response body, so "$.id" is its "id" field.
    @Test
    void register_success_returns201_withoutPassword() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"email\":\"" + EMAIL
                                + "\",\"password\":\"" + PASSWORD + "\",\"region\":\"EU\"}"))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.region").value("EU"))
                .andExpect(jsonPath("$.id").value(notNullValue()))
                .andExpect(jsonPath("$.username").value(USERNAME))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.createdAt").value(notNullValue()))
                // SECURITY: neither the password nor its hash may appear in the response.
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    /**
     * Required case 2: duplicate email.
     * Registers debra@example.com, then registers again with the same email (different username,
     * and different capitalisation to prove the email is normalized).
     * Expects 409 with {"message":"Email already registered"}, produced by the database constraint.
     */
    @Test
    void register_duplicateEmail_returns409() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson("another_user", "Debra@Example.com", PASSWORD)))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email already registered"));
    }

    /**
     * Invalid input is rejected with 400 (two requests).
     * Request 1: a valid body except an 11-character password → 400 with
     * {"message":"Invalid input","errors":{"password":"size must be between 12 and 64"}}.
     * Request 2: malformed JSON → 400 with {"message":"Invalid input"}; also confirms the exception
     * Spring throws for an unreadable body is HttpMessageNotReadableException (SPEC.md section 4).
     * Request 3: a valid body with region "XX" → 400 with an error for the region field
     * (docs/SPEC.md section 5: anything other than US, EU or UK is 400).
     */
    @Test
    void register_invalidInput_returns400() throws Exception {
        // Request 1: "elevenchars" is 11 characters, one below the minimum of 12.
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(USERNAME, EMAIL, "elevenchars")))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid input"))
                .andExpect(jsonPath("$.errors.password").value("size must be between 12 and 64"));

        // Request 2: the JSON is cut off (no closing quote or brace), so it cannot be parsed.
        MvcResult malformedResult = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"debra_s\",\"email\":"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid input"))
                .andReturn();

        // Confirm which exception reached GlobalExceptionHandler for the malformed body.
        assertInstanceOf(HttpMessageNotReadableException.class, malformedResult.getResolvedException());

        // Request 3: an unknown region code.
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"email\":\"" + EMAIL
                                + "\",\"password\":\"" + PASSWORD + "\",\"region\":\"XX\"}"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid input"))
                .andExpect(jsonPath("$.errors.region").value("must be US, EU or UK"));
    }

    // ------------------------------------------------------------------ login

    /**
     * Required case 3: successful login.
     * Registers a user, then sends POST /api/auth/login with the right email and password.
     * Expects 200 with accessToken, tokenType "Bearer" and expiresIn 900. Then checks the token
     * with the app's own JwtDecoder (which verifies the HS256 signature) and asserts that exp is
     * present, that the region claim is "US" (the default; docs/SPEC.md section 5), and that no
     * email or password claim is in the payload.
     */
    @Test
    void login_success_returns200_withSignedTokenHavingExp() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value(notNullValue()))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andReturn();

        // JsonPath.read pulls one field out of the JSON text: here the "accessToken" value.
        String token = JsonPath.read(loginResult.getResponse().getContentAsString(), "$.accessToken");

        // decode() throws if the signature is wrong, so reaching the next line proves the token is signed by us.
        Jwt decodedToken = jwtDecoder.decode(token);

        // exp must exist and be 900 seconds after iat.
        assertNotNull(decodedToken.getExpiresAt());
        assertEquals(decodedToken.getIssuedAt().plusSeconds(900), decodedToken.getExpiresAt());

        // The token carries the account's region (no region was sent, so the default US).
        assertEquals("US", decodedToken.getClaimAsString("region"));

        // SECURITY: the payload is readable by anyone, so it must not contain personal data.
        assertFalse(decodedToken.hasClaim("email"));
        assertFalse(decodedToken.hasClaim("password"));
    }

    /**
     * Required case 4: wrong password.
     * Registers a user, then logs in with the right email but a wrong password.
     * Expects 401 with the generic {"message":"Invalid email or password"}.
     */
    @Test
    void login_wrongPassword_returns401_genericMessage() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, "wrong-password-123")))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    /**
     * Generic login failure for an unknown email.
     * Logs in with an email that was never registered.
     * Expects exactly the same 401 and {"message":"Invalid email or password"} as a wrong password,
     * so an attacker cannot tell which emails exist.
     */
    @Test
    void login_unknownEmail_returnsSame401Message() throws Exception {
        // First get the wrong-password message for a real account, to compare against.
        registerUser(USERNAME, EMAIL, PASSWORD);
        MvcResult wrongPasswordResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, "wrong-password-123")))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andReturn();

        // Now the unknown email.
        MvcResult unknownEmailResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("nobody@example.com", PASSWORD)))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andReturn();

        // The two response bodies must be identical, character for character.
        assertEquals(wrongPasswordResult.getResponse().getContentAsString(),
                unknownEmailResult.getResponse().getContentAsString());
    }

    /**
     * Run 05-lockout AC-9 (SPEC-R2 section 4.2, D-69): ten wrong passwords lock the account, and
     * a locked account gets the same generic 401 as any other failure.
     * Registers a user, sends POST /api/auth/login with a wrong password 10 times, then with the
     * right password.
     * Expects 401 for each wrong attempt, and 401 with exactly {"message":"Invalid email or password"}
     * for the right password (no different status or message that would reveal the lock).
     */
    @Test
    void login_tenWrongPasswords_locksAccount_rightPasswordGetsGeneric401() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);

        // Ten failures inside the 15-minute window reach the limit and lock the account.
        for (int attempt = 0; attempt < 10; attempt++) {
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson(EMAIL, "wrong-password-123")))
                    .andExpect(status().isUnauthorized());
        }

        // SECURITY: the right password is refused with the exact generic body while locked.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Invalid email or password\"}"));
    }

    // ------------------------------------------------------------------ /api/users/me

    /**
     * Required case 5: /me with a valid token.
     * Registers, logs in, then sends GET /api/users/me with "Authorization: Bearer <token>".
     * Expects 200 with the same user JSON the register call returned (including the same createdAt
     * and region "US"), and no password field.
     */
    @Test
    void me_validToken_returns200_withOwnProfile() throws Exception {
        String registerBody = registerUser(USERNAME, EMAIL, PASSWORD);
        Integer registeredId = JsonPath.read(registerBody, "$.id");
        String registeredCreatedAt = JsonPath.read(registerBody, "$.createdAt");
        String token = loginAndGetToken(EMAIL, PASSWORD);

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(registeredId))
                .andExpect(jsonPath("$.username").value(USERNAME))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.region").value("US"))
                .andExpect(jsonPath("$.createdAt").value(registeredCreatedAt))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    /**
     * /me without a token.
     * Sends GET /api/users/me with no Authorization header.
     * Expects 401 from Spring Security, with a WWW-Authenticate header.
     */
    @Test
    void me_missingToken_returns401() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"));
    }

    /**
     * Required case 6: /me with a tampered token.
     * Logs in to get a real token, changes one character of its signature, and sends it to
     * GET /api/users/me. Expects 401, because the signature no longer matches.
     */
    @Test
    void me_tamperedToken_returns401() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);
        String token = loginAndGetToken(EMAIL, PASSWORD);

        // A JWT is "header.payload.signature". Change one character a few places into the
        // signature. (Not the very last character: in Base64URL its lowest bits can be padding,
        // so changing it might not change the decoded signature at all.)
        int signatureStart = token.lastIndexOf('.') + 1;
        int positionToChange = signatureStart + 5;
        char originalChar = token.charAt(positionToChange);
        char replacementChar = 'A';
        if (originalChar == 'A') {
            replacementChar = 'B';
        }
        String tamperedToken = token.substring(0, positionToChange)
                + replacementChar
                + token.substring(positionToChange + 1);

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + tamperedToken))
                .andDo(print())
                .andExpect(status().isUnauthorized());
    }

    /**
     * /me with an expired token.
     * Uses the app's own JwtEncoder to sign an otherwise valid token whose exp was 5 minutes ago,
     * and sends it to GET /api/users/me. Expects 401, because the decoder checks exp.
     */
    @Test
    void me_expiredToken_returns401() throws Exception {
        String registerBody = registerUser(USERNAME, EMAIL, PASSWORD);
        Integer userId = JsonPath.read(registerBody, "$.id");

        // Issued 20 minutes ago with the normal 15-minute lifetime, so it expired 5 minutes ago.
        Instant expiresAt = Instant.now().minusSeconds(5 * 60);
        Instant issuedAt = expiresAt.minusSeconds(900);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(userId))
                .claim("role", "USER")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();
        JwsHeader jwsHeader = JwsHeader.with(MacAlgorithm.HS256).build();
        String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(jwsHeader, claims)).getTokenValue();

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + expiredToken))
                .andDo(print())
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ storage and CORS

    /**
     * The stored password is a bcrypt hash, not plaintext.
     * Registers a user, then reads the row straight from the database.
     * Expects the password column to start with "{bcrypt}$2", use strength 12, and not equal the
     * submitted password.
     */
    @Test
    void storedPassword_isBcryptHash_notPlaintext() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);

        Optional<User> storedUser = userRepository.findByEmail(EMAIL);
        assertTrue(storedUser.isPresent());
        String storedPassword = storedUser.get().getPassword();

        assertTrue(storedPassword.startsWith("{bcrypt}$2"));
        // "$12$" is the work factor chosen in SecurityConfig.
        assertTrue(storedPassword.contains("$12$"));
        assertNotEquals(PASSWORD, storedPassword);
    }

    /**
     * CORS allows only the configured origin.
     * Sends two browser "preflight" OPTIONS requests to /api/auth/login: one from
     * http://localhost:8081 (allowed) and one from http://evil.example (not allowed).
     * Expects 200 with Access-Control-Allow-Origin: http://localhost:8081 for the first, and
     * 403 with no Access-Control-Allow-Origin header for the second.
     */
    @Test
    void cors_allowedOrigin_accepted_otherOrigin_rejected() throws Exception {
        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", "http://localhost:8081")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:8081"))
                .andExpect(header().string("Access-Control-Allow-Origin", not("*")));

        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type"))
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    // ------------------------------------------------------------------ legacy endpoints (M-02)

    /**
     * Legacy case 1 (docs/SPEC.md section 5): POST /register with a valid username and password.
     * Expects 200 and exactly the body {"message":"User registered successfully"}, with no token.
     */
    // content().string(...): compares the whole response body, character for character.
    @Test
    void legacyRegister_success_returns200_exactBody() throws Exception {
        mockMvc.perform(post("/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("legacy_user", PASSWORD)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(content().string("{\"message\":\"User registered successfully\"}"));
    }

    /**
     * Legacy case 2: POST /register with a username that already exists in another letter case.
     * Registers "legacy_user", then "LEGACY_USER".
     * Expects 409 and exactly {"message":"Username already exists"}, produced by the
     * uk_users_username constraint (no pre-check), whose collation ignores letter case.
     */
    @Test
    void legacyRegister_duplicateUsernameAnyCase_returns409_exactBody() throws Exception {
        mockMvc.perform(post("/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("legacy_user", PASSWORD)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("LEGACY_USER", PASSWORD)))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(content().string("{\"message\":\"Username already exists\"}"));
    }

    /**
     * Legacy case 3: POST /login with the username and password of an account made by POST /register.
     * Expects 200 and exactly {"message":"Login successful"}, with no token.
     */
    @Test
    void legacyLogin_success_returns200_exactBody() throws Exception {
        mockMvc.perform(post("/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("legacy_user", PASSWORD)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("legacy_user", PASSWORD)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(content().string("{\"message\":\"Login successful\"}"));
    }

    /**
     * Legacy case 4: POST /login with a wrong password, and with an unknown username.
     * Expects 401 and exactly {"message":"Invalid username or password"} for both.
     */
    @Test
    void legacyLogin_wrongPasswordOrUnknownUser_returns401_exactBody() throws Exception {
        mockMvc.perform(post("/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("legacy_user", PASSWORD)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("legacy_user", "wrong-password-123")))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Invalid username or password\"}"));

        mockMvc.perform(post("/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(legacyJson("nobody_here", PASSWORD)))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Invalid username or password\"}"));
    }

    // ------------------------------------------------------------------ refresh tokens (run 06)

    /**
     * Run 06-refresh-tokens AC-6 (with AC-1 to AC-3; SPEC-R2 section 4.3, REQ-SEC-003 to 005):
     * login, refresh, then replay the first refresh token.
     * Sends: register; login; POST /api/v1/auth/refresh with A; the same with A again; then with B.
     * Expects: login keeps every old field and adds refreshToken (43 Base64URL characters) and
     * refreshExpiresAt; the first refresh is 200 with a new access token and a different refresh
     * token B; the replay of A is 401 with exactly {"message":"Please sign in again"}; B is then
     * also 401 with the same body, because the replay revoked the whole family.
     */
    @Test
    void refresh_rotates_replayRevokesFamily() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);

        // Login: the graded fields plus the two new refresh fields.
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value(notNullValue()))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.refreshExpiresAt").value(notNullValue()))
                .andReturn();
        String loginBody = loginResult.getResponse().getContentAsString();
        String accessToken = JsonPath.read(loginBody, "$.accessToken");
        String refreshA = JsonPath.read(loginBody, "$.refreshToken");
        assertNotNull(accessToken);
        assertTrue(refreshA.matches("^[A-Za-z0-9_-]{43}$"), "refreshToken must be 43 Base64URL characters");

        // First refresh with A: a new pair. (No print(): the body holds tokens.)
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value(notNullValue()))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.refreshExpiresAt").value(notNullValue()))
                .andReturn();
        String refreshB = JsonPath.read(refreshResult.getResponse().getContentAsString(), "$.refreshToken");
        assertTrue(refreshB.matches("^[A-Za-z0-9_-]{43}$"));
        assertNotEquals(refreshA, refreshB);

        // SECURITY: replaying A is treated as theft: 401 with the exact message.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshA)))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Please sign in again\"}"));

        // SECURITY: the replay revoked the family, so B no longer works either.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshB)))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Please sign in again\"}"));
    }

    /**
     * Run 06-refresh-tokens AC-4: an unknown refresh token gets the same 401.
     * Sends: POST /api/v1/auth/refresh with a well-formed token that was never issued.
     * Expects: 401 with exactly {"message":"Please sign in again"}.
     */
    @Test
    void refresh_unknownToken_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Please sign in again\"}"));
    }

    /**
     * Run 06-refresh-tokens AC-5: logout revokes the family; logout with an unknown token is 204.
     * Sends: register; login; POST /api/v1/auth/logout with the login's refresh token; then
     * POST /api/v1/auth/refresh with that token; then POST /api/v1/auth/logout with "unknown".
     * Expects: 204; then 401 {"message":"Please sign in again"}; then 204.
     */
    @Test
    void logout_revokesFamily_unknownTokenIs204() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        String refreshToken = JsonPath.read(loginResult.getResponse().getContentAsString(), "$.refreshToken");

        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshToken)))
                .andDo(print())
                .andExpect(status().isNoContent());

        // The signed-out token no longer refreshes.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshToken)))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Please sign in again\"}"));

        // SECURITY: an unknown token is also 204, so logout reveals nothing about which tokens exist.
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson("unknown")))
                .andDo(print())
                .andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------------ password and consent (run 07)

    /**
     * Run 07-password-and-consent AC-3 (with AC-1; SPEC-R2 section 4.3, REQ-ACC-029, 031): a
     * password change ends every sign-in and swaps which password works.
     * Sends: register; login (access token A, refresh token R); PUT /api/v1/users/me/password with
     * Bearer A and {"currentPassword":PASSWORD,"newPassword":"new-horse-battery-22"}; then POST
     * /api/v1/auth/refresh with R; then login with the old password; then with the new one.
     * Expects: 204; then 401 for the refresh (R was revoked); 401 for the old password; 200 for
     * the new password.
     */
    @Test
    void changePassword_revokesRefreshTokens_oldPasswordFails_newPasswordWorks() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        String loginBody = loginResult.getResponse().getContentAsString();
        String accessToken = JsonPath.read(loginBody, "$.accessToken");
        String refreshToken = JsonPath.read(loginBody, "$.refreshToken");

        // The change itself: 204, no body. (No print(): the request holds passwords.)
        mockMvc.perform(put("/api/v1/users/me/password")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordJson(PASSWORD, "new-horse-battery-22")))
                .andExpect(status().isNoContent());

        // SECURITY: the refresh token issued before the change no longer works.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshJson(refreshToken)))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        // The old password no longer signs in.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isUnauthorized());

        // The new password does.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, "new-horse-battery-22")))
                .andExpect(status().isOk());
    }

    /**
     * Run 07-password-and-consent AC-2: a wrong current password and a too-short new password
     * are both refused with 400.
     * Sends: PUT /api/v1/users/me/password with a valid token and (1) a wrong current password;
     * (2) the right current password and the 11-character new password "elevenchars".
     * Expects: (1) 400 with exactly {"message":"Current password is incorrect"}; (2) 400 with
     * "Invalid input" and an error for the newPassword field. The original password still signs in.
     */
    @Test
    void changePassword_wrongCurrentOrShortNew_returns400() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);
        String token = loginAndGetToken(EMAIL, PASSWORD);

        // Request 1: wrong current password.
        mockMvc.perform(put("/api/v1/users/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordJson("wrong-password-123", "new-horse-battery-22")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("{\"message\":\"Current password is incorrect\"}"));

        // Request 2: "elevenchars" is 11 characters, one below the minimum of 12.
        mockMvc.perform(put("/api/v1/users/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordJson(PASSWORD, "elevenchars")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid input"))
                .andExpect(jsonPath("$.errors.newPassword").exists());

        // Nothing changed: the original password still signs in.
        loginAndGetToken(EMAIL, PASSWORD);
    }

    /**
     * Run 07-password-and-consent AC-4 (SPEC-R2 section 4.5, REQ-DAT-016): registration accepts
     * an optional marketingConsent, default false, and /me shows it.
     * Sends: register with "marketingConsent":true; GET /api/users/me for that user; register a
     * second user without the field.
     * Expects: the first register response and /me have marketingConsent true; the second
     * register response has marketingConsent false.
     */
    @Test
    void register_marketingConsent_optional_defaultFalse_shownOnMe() throws Exception {
        // With consent ticked.
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"email\":\"" + EMAIL
                                + "\",\"password\":\"" + PASSWORD + "\",\"marketingConsent\":true}"))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.marketingConsent").value(true));
        String token = loginAndGetToken(EMAIL, PASSWORD);
        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.marketingConsent").value(true));

        // Without the field: no consent.
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson("second_user", "second@example.com", PASSWORD)))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.marketingConsent").value(false));
    }

    /**
     * Run 07-password-and-consent AC-5 (SPEC-R2 section 4.5, REQ-DAT-017 to 019): consent can be
     * withdrawn and granted again on its own endpoint; both settings endpoints need a token.
     * Sends: PUT /api/v1/users/me/marketing-consent {"granted":false}, then {"granted":true}, with
     * a valid token; then both PUT endpoints with no Authorization header.
     * Expects: 200 {granted false, policyVersion "2026-12", changedAt present}; then 200 with
     * granted true; then 401 for each request without a token.
     */
    @Test
    void marketingConsent_toggle_returnsState_andBothEndpointsNeedToken() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);
        String token = loginAndGetToken(EMAIL, PASSWORD);

        // Withdraw.
        mockMvc.perform(put("/api/v1/users/me/marketing-consent")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"granted\":false}"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.granted").value(false))
                .andExpect(jsonPath("$.policyVersion").value("2026-12"))
                .andExpect(jsonPath("$.changedAt").value(notNullValue()));

        // Grant.
        mockMvc.perform(put("/api/v1/users/me/marketing-consent")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"granted\":true}"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.granted").value(true))
                .andExpect(jsonPath("$.policyVersion").value("2026-12"))
                .andExpect(jsonPath("$.changedAt").value(notNullValue()));

        // SECURITY: without a token, both settings endpoints are refused.
        mockMvc.perform(put("/api/v1/users/me/marketing-consent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"granted\":true}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/users/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordJson(PASSWORD, "new-horse-battery-22")))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Registers a user and checks that it worked.
     *
     * @return the 201 response body (the user JSON)
     */
    private String registerUser(String username, String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(username, email, password)))
                .andDo(print())
                .andExpect(status().isCreated())
                .andReturn();
        return result.getResponse().getContentAsString();
    }

    /**
     * Logs in and returns the access token from the 200 response.
     *
     * @return the JWT string
     */
    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, password)))
                .andDo(print())
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    /** @return a register request body as JSON text */
    private String registerJson(String username, String email, String password) {
        return "{\"username\":\"" + username + "\",\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    /** @return a legacy register or login body as JSON text */
    private String legacyJson(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    /** @return a refresh or logout request body as JSON text (run 06-refresh-tokens) */
    private String refreshJson(String refreshToken) {
        return "{\"refreshToken\":\"" + refreshToken + "\"}";
    }

    /** @return a change-password request body as JSON text (run 07-password-and-consent) */
    private String changePasswordJson(String currentPassword, String newPassword) {
        return "{\"currentPassword\":\"" + currentPassword + "\",\"newPassword\":\"" + newPassword + "\"}";
    }

    /** @return a login request body as JSON text */
    private String loginJson(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    /**
     * Run 06 review finding 3. Rule (SPEC-R2 4.3): refresh answers 401 "Please sign in again" for
     * anything else, and logout is 204 always, even with an empty or unreadable body.
     * Sends: refresh with no body and with broken JSON; logout with no body and with broken JSON.
     * Expects: 401 with exactly {"message":"Please sign in again"} twice; 204 twice.
     */
    @Test
    void refreshAndLogout_withEmptyOrBrokenBody_keepTheirContract() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Please sign in again\"}"));
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"message\":\"Please sign in again\"}"));
        mockMvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isNoContent());
    }

    /**
     * Run 07 review. Rule: a password change revokes every live refresh token of the account in
     * one statement, and a token revoked earlier keeps its original revocation time.
     * Sends: three logins (three families); logout of the first (revoked earlier); then a
     * password change with the second login's access token.
     * Expects: every token of the user is revoked; the first one's revokedAt is unchanged.
     */
    @Test
    void passwordChange_revokesLiveTokens_keepsEarlierRevocations() throws Exception {
        registerUser(USERNAME, EMAIL, PASSWORD);
        String firstRefresh = JsonPath.read(loginBody(), "$.refreshToken");
        String secondBody = loginBody();
        loginBody();
        mockMvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + firstRefresh + "\"}"))
                .andExpect(status().isNoContent());
        RefreshToken firstRow = refreshTokenRepository.findByTokenHash(RefreshTokenService.hash(firstRefresh)).orElseThrow();
        Instant firstRevokedAt = firstRow.getRevokedAt();
        assertNotNull(firstRevokedAt);

        String accessToken = JsonPath.read(secondBody, "$.accessToken");
        mockMvc.perform(put("/api/v1/users/me/password").header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordJson(PASSWORD, "new-horse-battery-22")))
                .andExpect(status().isNoContent());

        Long userId = userRepository.findByEmail(EMAIL).orElseThrow().getId();
        for (RefreshToken row : refreshTokenRepository.findByUserId(userId)) {
            assertNotNull(row.getRevokedAt());
        }
        RefreshToken firstAfter = refreshTokenRepository.findByTokenHash(RefreshTokenService.hash(firstRefresh)).orElseThrow();
        assertEquals(firstRevokedAt, firstAfter.getRevokedAt());
    }

    /** @return the JSON body of a successful login of the test account */
    private String loginBody() throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
