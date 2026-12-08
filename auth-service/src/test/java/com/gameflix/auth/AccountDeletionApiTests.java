package com.gameflix.auth;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for account deletion and recovery (run 24-account-deletion, spec.md AC-1 and
 * AC-2; idea.md "Done when" 4: delete, sign-in refused, recover, sign-in works; docs/SPEC-R2.md
 * section 4.6; REQ-DAT-008 to 010).
 *
 * <p>Where it sits: like {@link DataExportApiTests}, these tests start the whole application
 * against the real MySQL database {@code auth_test} and send HTTP requests through MockMvc. The
 * Catalog and Subscription clients are Mockito stand-ins, so no other service needs to run.
 *
 * <p>Requires: the project's Compose MySQL with the {@code auth_test} database, and the values
 * from {@code .env} (run through {@code scripts/with-env.sh auth}).
 */
// @SpringBootTest: start the full application, exactly as ./mvnw spring-boot:run would.
@SpringBootTest
// @AutoConfigureMockMvc: create a MockMvc object that sends requests through the real security filters.
@AutoConfigureMockMvc
// @ActiveProfiles("test"): also load application-test.properties (the auth_test database).
@ActiveProfiles("test")
class AccountDeletionApiTests {

    // The sample account of the run's idea.md.
    private static final String USERNAME = "debra_s";
    private static final String EMAIL = "debra@example.com";
    private static final String PASSWORD = "correct-horse-battery-1";

    private static final String RESTORED = "Your account has been restored. Sign in to continue.";
    private static final String CODE_NOT_VALID = "That recovery code is not valid";

    private final MockMvc mockMvc;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final ProfileRepository profileRepository;
    private final DataExportRepository dataExportRepository;

    // @MockitoBean: Mockito stand-ins for the two clients, so no Catalog or Subscription Service
    // needs to run. A mock's void methods (endAllSessions) simply succeed.
    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    /**
     * Receives the objects the tests need from the running application.
     *
     * @param mockMvc                sends fake HTTP requests to the app
     * @param userRepository         used to clear the users table and read the stored hash
     * @param refreshTokenRepository used to clear refresh tokens (they reference users)
     * @param profileRepository      used to clear profiles (they reference users)
     * @param dataExportRepository   used to clear exports (they reference users)
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    AccountDeletionApiTests(MockMvc mockMvc, UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                            ProfileRepository profileRepository, DataExportRepository dataExportRepository) {
        this.mockMvc = mockMvc;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.profileRepository = profileRepository;
        this.dataExportRepository = dataExportRepository;
    }

    /**
     * Empties the tables so every test starts from the same clean state: exports, refresh tokens
     * and profiles first, because each one points at a user. Subscription reports no
     * subscription, so deletion is allowed.
     */
    // @BeforeEach: JUnit runs this method before every single test.
    @BeforeEach
    void clearUsers() {
        dataExportRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        profileRepository.deleteAll();
        userRepository.deleteAll();

        when(subscriptionClient.exportMyData(anyString()))
                .thenReturn(Map.of("subscriptions", List.of(), "invoices", List.of(), "sessions", List.of()));
    }

    /**
     * Rule AC-1 and AC-2 (idea.md "Done when" 4): delete, sign-in refused, recover, sign-in
     * works; only the code's hash is stored.
     * Sends: register and sign in debra_s; POST /api/v1/users/me/deletion {password,
     * confirmUsername}; POST /api/auth/login; POST /api/v1/account-recovery {username,
     * recoveryCode}; POST /api/auth/login.
     * Expects: 200 with recoveryCode and recoverableUntil; users.recovery_code_hash set and not
     * the code; login 401; recovery 200 {"message": RESTORED}; login 200.
     */
    @Test
    void deleteThenRecover_signInRefusedThenWorks() throws Exception {
        registerUser();
        String token = accessToken();

        String code = requestDeletion(token);

        // SECURITY: the database holds a hash, never the code itself.
        User stored = userRepository.findByUsername(USERNAME).orElseThrow();
        assertNotNull(stored.getRecoveryCodeHash());
        assertNotEquals(code, stored.getRecoveryCodeHash());
        assertFalse(stored.getRecoveryCodeHash().contains(code.replace("-", "")));
        assertEquals(AccountStatus.PENDING_DELETION, stored.getStatus());

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson()))
                .andExpect(status().isUnauthorized());

        // SECURITY: recovery is public (the user cannot sign in); the code is the credential.
        mockMvc.perform(post("/api/v1/account-recovery").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"recoveryCode\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(RESTORED));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson()))
                .andExpect(status().isOk());
    }

    /**
     * Rule AC-2 (idea.md failure cases: a wrong recovery code → 400).
     * Sends: delete the account, then POST /api/v1/account-recovery with a wrong code.
     * Expects: 400 {"message":"That recovery code is not valid"}; sign-in still refused.
     */
    @Test
    void recover_wrongCode_is400() throws Exception {
        registerUser();
        requestDeletion(accessToken());

        mockMvc.perform(post("/api/v1/account-recovery").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"recoveryCode\":\"AAAAA-BBBBB-CCCCC-DDDDD\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(CODE_NOT_VALID));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson()))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Rule (spec.md contract: the deletion request needs the user's token).
     * Sends: POST /api/v1/users/me/deletion with no Authorization header.
     * Expects: 401.
     */
    @Test
    void requestDeletion_withoutToken_is401() throws Exception {
        mockMvc.perform(post("/api/v1/users/me/deletion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\",\"confirmUsername\":\"" + USERNAME + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Asks for deletion of debra_s and checks the 200 answer.
     *
     * @param token the access token
     * @return the recovery code
     */
    private String requestDeletion(String token) throws Exception {
        String body = mockMvc.perform(post("/api/v1/users/me/deletion")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\",\"confirmUsername\":\"" + USERNAME + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recoveryCode").isNotEmpty())
                .andExpect(jsonPath("$.recoverableUntil").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.recoveryCode");
    }

    /** Registers debra_s and checks it was 201. */
    private void registerUser() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"email\":\"" + EMAIL
                                + "\",\"password\":\"" + PASSWORD + "\",\"region\":\"US\"}"))
                .andExpect(status().isCreated());
    }

    /** @return the JSON body of a login of debra_s */
    private static String loginJson() {
        return "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}";
    }

    /** @return the access token of a successful login of debra_s */
    private String accessToken() throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
