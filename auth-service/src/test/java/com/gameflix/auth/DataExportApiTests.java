package com.gameflix.auth;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for the data export (run 23-data-export, spec.md AC-2 to AC-4; idea.md
 * "Done when" 5; docs/SPEC-R2.md section 4.6; REQ-DAT-001 to 003, 005 to 007).
 *
 * <p>Where it sits: like {@link ProfileApiTests}, these tests start the whole application against
 * the real MySQL database {@code auth_test} and send HTTP requests through MockMvc. The Catalog
 * and Subscription clients are Mockito stand-ins, so no other service needs to run.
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
class DataExportApiTests {

    // The sample account of the run's idea.md.
    private static final String USERNAME = "debra_s";
    private static final String EMAIL = "debra@example.com";
    private static final String PASSWORD = "correct-horse-battery";

    // The fixed refusal of an expired, used or unknown link (spec.md contract).
    private static final String GONE_MESSAGE = "This download link has expired or was already used";

    private final MockMvc mockMvc;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final ProfileRepository profileRepository;
    private final DataExportRepository dataExportRepository;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    // @MockitoBean: Mockito stand-ins for the two clients, so no Catalog or Subscription Service
    // needs to run. Each test says what they answer.
    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    /**
     * Receives the objects the tests need from the running application.
     *
     * @param mockMvc                sends fake HTTP requests to the app
     * @param userRepository         used to clear the users table
     * @param refreshTokenRepository used to clear refresh tokens (they reference users)
     * @param profileRepository      used to clear profiles (they reference users)
     * @param dataExportRepository   used to clear exports (they reference users) and to count them
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    DataExportApiTests(MockMvc mockMvc, UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                       ProfileRepository profileRepository, DataExportRepository dataExportRepository) {
        this.mockMvc = mockMvc;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.profileRepository = profileRepository;
        this.dataExportRepository = dataExportRepository;
    }

    /**
     * Empties the tables so every test starts from the same clean state: exports, refresh tokens
     * and profiles first, because each one points at a user. Both clients answer small maps.
     */
    // @BeforeEach: JUnit runs this method before every single test.
    @BeforeEach
    void clearUsers() {
        dataExportRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        profileRepository.deleteAll();
        userRepository.deleteAll();

        when(catalogClient.exportMyData(anyString()))
                .thenReturn(Map.of("favorites", List.of(), "playHistory", List.of()));
        when(subscriptionClient.exportMyData(anyString()))
                .thenReturn(Map.of("subscriptions", List.of(), "invoices", List.of(), "sessions", List.of()));
    }

    /**
     * Removes this class's exports afterwards, so the other test classes can still delete users
     * (a data_export row points at its user).
     */
    // @AfterEach: JUnit runs this method after every single test.
    @AfterEach
    void removeExports() {
        dataExportRepository.deleteAll();
    }

    /**
     * Rule AC-2 to AC-4 (idea.md "Done when" 5): request an export, download it once (200 with
     * the attachment header and the five keys), then again (410).
     * Sends: register and sign in debra_s; POST /api/v1/users/me/exports with the access token;
     * GET /api/v1/exports/{downloadToken} with no token, twice.
     * Expects: 201 with exportId, a 43-character downloadToken and expiresAt; the first GET 200,
     * Content-Disposition with "attachment" and "gameflix-export.json", a body whose keys are
     * exactly account, profiles, consent, catalog, subscription, account.username "debra_s", and
     * no "password"; the second GET 410 {"message": GONE_MESSAGE}.
     */
    // @SuppressWarnings("unchecked"): the downloaded JSON is read as a plain map.
    @SuppressWarnings("unchecked")
    @Test
    void requestThenDownloadOnce_thenGone() throws Exception {
        registerUser();
        String token = accessToken();

        String created = mockMvc.perform(post("/api/v1/users/me/exports").header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exportId").isNumber())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String downloadToken = JsonPath.read(created, "$.downloadToken");
        assertEquals(43, downloadToken.length());

        // SECURITY: the download needs no sign-in; the link itself is the secret.
        MockHttpServletResponse download = mockMvc.perform(get("/api/v1/exports/" + downloadToken))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        String disposition = download.getHeader("Content-Disposition");
        assertNotNull(disposition, "the download must carry a Content-Disposition header");
        assertTrue(disposition.contains("attachment"));
        assertTrue(disposition.contains("gameflix-export.json"));

        String body = download.getContentAsString();
        Map<String, Object> document = jsonMapper.readValue(body, Map.class);
        assertEquals(Set.of("account", "profiles", "consent", "catalog", "subscription"), document.keySet());
        Map<String, Object> account = (Map<String, Object>) document.get("account");
        assertEquals(USERNAME, account.get("username"));
        assertFalse(body.toLowerCase().contains("password"), "the export must not mention a password");

        mockMvc.perform(get("/api/v1/exports/" + downloadToken))
                .andDo(print())
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value(GONE_MESSAGE));
    }

    /**
     * Rule AC-4 (idea.md failure cases: an unknown token → 410).
     * Sends: GET /api/v1/exports/not-a-real-token with no Authorization header.
     * Expects: 410 {"message": GONE_MESSAGE}.
     */
    @Test
    void download_unknownToken_is410() throws Exception {
        mockMvc.perform(get("/api/v1/exports/not-a-real-token"))
                .andDo(print())
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value(GONE_MESSAGE));
    }

    /**
     * Rule (spec.md contract: the request needs the user's token).
     * Sends: POST /api/v1/users/me/exports with no Authorization header.
     * Expects: 401; no export row.
     */
    @Test
    void request_withoutToken_is401() throws Exception {
        mockMvc.perform(post("/api/v1/users/me/exports"))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        assertEquals(0L, dataExportRepository.count());
    }

    /**
     * Rule AC-2 (idea.md failure cases: Catalog unreachable while collecting → 503 and no export
     * row).
     * Sends: register and sign in; the mocked Catalog client throws ExportUnavailableException;
     * POST /api/v1/users/me/exports with the access token.
     * Expects: 503 {"message":"Your data cannot be collected right now. Please try again later."};
     * the number of data_export rows is unchanged.
     */
    @Test
    void request_catalogUnavailable_is503AndStoresNothing() throws Exception {
        registerUser();
        String token = accessToken();
        when(catalogClient.exportMyData(anyString())).thenThrow(ExportUnavailableException.class);
        long rowsBefore = dataExportRepository.count();

        mockMvc.perform(post("/api/v1/users/me/exports").header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message")
                        .value("Your data cannot be collected right now. Please try again later."));

        assertEquals(rowsBefore, dataExportRepository.count());
    }

    // ------------------------------------------------------------------ helpers

    /** Registers debra_s and checks it was 201. */
    private void registerUser() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\",\"email\":\"" + EMAIL
                                + "\",\"password\":\"" + PASSWORD + "\",\"region\":\"US\"}"))
                .andExpect(status().isCreated());
    }

    /** @return the access token of a successful login of debra_s */
    private String accessToken() throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
