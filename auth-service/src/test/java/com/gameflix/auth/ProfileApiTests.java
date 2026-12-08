package com.gameflix.auth;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for profiles (run 09-profiles-api, spec.md AC-1 to AC-8; docs/SPEC-R2.md
 * sections 3.4 and 4.4; REQ-ACC-032 to 037, 039, 040).
 *
 * <p>Where it sits: like {@link AuthApiTests}, these tests start the whole application against
 * the real MySQL database {@code auth_test} and send HTTP requests through MockMvc. They cover the
 * {@code /api/v1/accounts/{accountId}/profiles} endpoints, the {@code profileId} claim in the
 * access token after login, select and refresh, and the two new fields of
 * {@code GET /api/users/me}.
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
class ProfileApiTests {

    // The sample account of the run's idea.md, and a second account for the 403 checks.
    private static final String USERNAME = "debra_s";
    private static final String EMAIL = "debra@example.com";
    private static final String OTHER_USERNAME = "other_user";
    private static final String OTHER_EMAIL = "other@example.com";
    private static final String ADMIN_USERNAME = "admin_user";
    private static final String ADMIN_EMAIL = "admin_user@example.com";
    private static final String PASSWORD = "correct-horse-battery";

    private final MockMvc mockMvc;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final ProfileRepository profileRepository;
    private final DataExportRepository dataExportRepository;
    private final AuditLogRepository auditLogRepository;
    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    // @MockitoBean (run 14): a Mockito stand-in for the Catalog client, so deleting a profile does
    // not need a running Catalog Service. Nothing stubbed: deleteProfileLibrary then does nothing.
    @MockitoBean
    private CatalogClient catalogClient;

    /**
     * Receives the objects the tests need from the running application.
     *
     * @param mockMvc                sends fake HTTP requests to the app
     * @param userRepository         used to clear the users table
     * @param refreshTokenRepository used to clear refresh tokens first (they reference users)
     * @param profileRepository      used to clear profiles (they reference users) and to count them
     * @param auditLogRepository     used to read the PROFILE_DELETED row
     * @param jdbcTemplate           used to make one test user an ADMIN (no endpoint does that)
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    ProfileApiTests(MockMvc mockMvc, UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                    ProfileRepository profileRepository, DataExportRepository dataExportRepository,
                    AuditLogRepository auditLogRepository, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.profileRepository = profileRepository;
        this.dataExportRepository = dataExportRepository;
        this.auditLogRepository = auditLogRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Empties the tables so every test starts from the same clean state: refresh tokens and
     * profiles first, because each one points at a user.
     */
    // @BeforeEach: JUnit runs this method before every single test.
    @BeforeEach
    void clearUsers() {
        refreshTokenRepository.deleteAll();
        profileRepository.deleteAll();
        dataExportRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ------------------------------------------------------------------ AC-1 registration

    /**
     * Rule AC-1 (REQ-ACC-033): registration (both contracts) creates one profile named after the
     * username with avatar-1.
     * Sends: POST /api/auth/register for debra_s, login, GET /api/v1/accounts/{id}/profiles with
     * that token; then legacy POST /register for legacy_user.
     * Expects: 200 with one entry {profileId, "debra_s", "avatar-1"}; legacy register 200 (its
     * unchanged contract) and the legacy account also has exactly one profile, named legacy_user.
     */
    @Test
    void register_createsOneDefaultProfile() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        String token = accessToken(loginBody(EMAIL));

        mockMvc.perform(get(profilesPath(accountId)).header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].profileId").value(notNullValue()))
                .andExpect(jsonPath("$[0].name").value(USERNAME))
                .andExpect(jsonPath("$[0].avatarId").value("avatar-1"));

        mockMvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"legacy_user\",\"password\":\"" + PASSWORD + "\"}"))
                .andDo(print())
                .andExpect(status().isOk());
        Long legacyId = userRepository.findByUsername("legacy_user").orElseThrow().getId();
        assertEquals(1L, profileRepository.countByUserId(legacyId));
        assertEquals("legacy_user", profileRepository.findByUserIdOrderByIdAsc(legacyId).get(0).getName());
    }

    // ------------------------------------------------------------------ AC-2 create

    /**
     * Rule AC-2 (REQ-ACC-032): POST creates a profile; a bad avatar or name is 400; the sixth is 409.
     * Sends: POST {"Kid","avatar-3"}; POST {"Kid","avatar-99"}; POST a 31-character name; POST
     * "   "; three more valid POSTs (five in all); then a sixth.
     * Expects: 201 {profileId, "Kid", "avatar-3"}; 400; 400; 400; 201 three times; 409
     * {"message":"An account can have up to five profiles"}; the account has five profiles.
     */
    @Test
    void create_201_badInput400_sixth409() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        String token = accessToken(loginBody(EMAIL));

        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("Kid", "avatar-3")))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profileId").value(notNullValue()))
                .andExpect(jsonPath("$.name").value("Kid"))
                .andExpect(jsonPath("$.avatarId").value("avatar-3"));

        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("Kid", "avatar-99")))
                .andDo(print())
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("a".repeat(31), "avatar-3")))
                .andDo(print())
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("   ", "avatar-3")))
                .andDo(print())
                .andExpect(status().isBadRequest());

        for (int i = 3; i <= 5; i++) {
            createProfile(accountId, token, "Kid " + i, "avatar-" + i);
        }

        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("Sixth", "avatar-6")))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("An account can have up to five profiles"));
        assertEquals(5L, profileRepository.countByUserId(accountId));
    }

    // ------------------------------------------------------------------ AC-3 rename

    /**
     * Rule AC-3 (D-13 reading of REQ-ACC-034): PUT renames and changes the avatar of the same
     * profile; nothing is deleted.
     * Sends: POST {"Kid","avatar-2"}; PUT .../{id} {"Kiddo","avatar-3"}; GET the list.
     * Expects: 200 with the same profileId, "Kiddo", "avatar-3"; the list still has two entries.
     */
    @Test
    void update_renames_keepsId() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        String token = accessToken(loginBody(EMAIL));
        long kidId = createProfile(accountId, token, "Kid", "avatar-2");

        mockMvc.perform(put(profilesPath(accountId) + "/" + kidId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("Kiddo", "avatar-3")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileId").value(kidId))
                .andExpect(jsonPath("$.name").value("Kiddo"))
                .andExpect(jsonPath("$.avatarId").value("avatar-3"));

        mockMvc.perform(get(profilesPath(accountId)).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    // ------------------------------------------------------------------ AC-4 delete

    /**
     * Rule AC-4 (REQ-ACC-035): DELETE removes a profile and is audited; the last one cannot be
     * deleted.
     * Sends: POST "Kid"; DELETE .../{kid}; then DELETE the remaining (default) profile.
     * Expects: 204; the newest audit rows include PROFILE_DELETED for resource PROFILE and the
     * kid's id; 409 {"message":"You cannot delete your last profile"}; one profile remains.
     */
    @Test
    void delete_204_audited_last409() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        String token = accessToken(loginBody(EMAIL));
        long kidId = createProfile(accountId, token, "Kid", "avatar-3");

        mockMvc.perform(delete(profilesPath(accountId) + "/" + kidId).header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isNoContent());

        boolean audited = auditLogRepository.findAllByOrderByOccurredAtDescIdDesc(PageRequest.of(0, 50)).stream()
                .anyMatch(entry -> "PROFILE_DELETED".equals(entry.getAction())
                        && "PROFILE".equals(entry.getResourceType())
                        && String.valueOf(kidId).equals(entry.getResourceId()));
        assertTrue(audited, "a PROFILE_DELETED audit row for the deleted profile");

        long lastId = profileRepository.findByUserIdOrderByIdAsc(accountId).get(0).getId();
        mockMvc.perform(delete(profilesPath(accountId) + "/" + lastId).header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("You cannot delete your last profile"));
        assertEquals(1L, profileRepository.countByUserId(accountId));
    }

    /**
     * Run 14 (spec.md AC-4; idea.md "Behavior" 5). Rule: Auth asks Catalog to delete the
     * profile's library first, forwarding the user's own access token.
     * Sends: POST "Kid"; DELETE .../{kid} with the user's token.
     * Expects: 204; catalogClient.deleteProfileLibrary(that token, kid's id) called once.
     */
    @Test
    void delete_forwardsUsersTokenToCatalog() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        String token = accessToken(loginBody(EMAIL));
        long kidId = createProfile(accountId, token, "Kid", "avatar-3");

        mockMvc.perform(delete(profilesPath(accountId) + "/" + kidId).header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(catalogClient).deleteProfileLibrary(token, kidId);
    }

    /**
     * Run 14 (spec.md AC-4; idea.md "Behavior" 5). Rule: when Catalog is unreachable the profile
     * delete answers 503 and the profile is not deleted.
     * Sends: POST "Kid"; DELETE .../{kid} while deleteProfileLibrary throws
     * CatalogUnavailableException; then GET the profile list.
     * Expects: 503 {"message":"Profiles cannot be deleted right now. Please try again later."};
     * the list still has two profiles.
     */
    @Test
    void delete_catalogUnavailable_503_profileKept() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        String token = accessToken(loginBody(EMAIL));
        long kidId = createProfile(accountId, token, "Kid", "avatar-3");
        doThrow(new CatalogUnavailableException()).when(catalogClient).deleteProfileLibrary(anyString(), anyLong());

        mockMvc.perform(delete(profilesPath(accountId) + "/" + kidId).header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Profiles cannot be deleted right now. Please try again later."));

        mockMvc.perform(get(profilesPath(accountId)).header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        assertEquals(2L, profileRepository.countByUserId(accountId));
    }

    // ------------------------------------------------------------------ AC-5 ownership

    /**
     * Rule AC-5 (REQ-ACC-036): another account's token is refused; an ADMIN may read but not
     * change.
     * Sends: as other_user, GET and POST on debra_s's profiles; as an ADMIN (admin_user, made
     * ADMIN in the database before login), GET and POST on debra_s's profiles.
     * Expects: 403 {"message":"This account belongs to another user"} twice; ADMIN GET 200 with
     * one entry; ADMIN POST 403 with the same message; debra_s still has one profile.
     */
    @Test
    void otherAccount403_adminMayGetButNotPost() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        registerUser(OTHER_USERNAME, OTHER_EMAIL);
        String otherToken = accessToken(loginBody(OTHER_EMAIL));

        mockMvc.perform(get(profilesPath(accountId)).header("Authorization", "Bearer " + otherToken))
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("This account belongs to another user"));
        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("Intruder", "avatar-2")))
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("This account belongs to another user"));

        long adminId = registerUser(ADMIN_USERNAME, ADMIN_EMAIL);
        jdbcTemplate.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", adminId);
        String adminToken = accessToken(loginBody(ADMIN_EMAIL));
        assertEquals("ADMIN", claims(adminToken).get("role"));

        mockMvc.perform(get(profilesPath(accountId)).header("Authorization", "Bearer " + adminToken))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
        mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson("ByAdmin", "avatar-2")))
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("This account belongs to another user"));
        assertEquals(1L, profileRepository.countByUserId(accountId));
    }

    // ------------------------------------------------------------------ AC-6 login token

    /**
     * Rule AC-6 (REQ-ACC-039; SPEC-R2 3.4): the login access token carries profileId only when
     * the account has exactly one profile.
     * Sends: login with one profile; POST a second profile; login again.
     * Expects: the first token's payload has a numeric profileId equal to the default profile's
     * id; the second token's payload has no profileId.
     */
    @Test
    void loginToken_hasProfileIdWithOne_noneWithTwo() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        long defaultId = profileRepository.findByUserIdOrderByIdAsc(accountId).get(0).getId();

        Map<String, Object> first = claims(accessToken(loginBody(EMAIL)));
        assertInstanceOf(Number.class, first.get("profileId"), "profileId is a number");
        assertEquals(defaultId, ((Number) first.get("profileId")).longValue());

        createProfile(accountId, accessToken(loginBody(EMAIL)), "Kid", "avatar-3");

        Map<String, Object> second = claims(accessToken(loginBody(EMAIL)));
        assertFalse(second.containsKey("profileId"), "no profileId with two profiles");
    }

    // ------------------------------------------------------------------ AC-7 select

    /**
     * Rule AC-7 (REQ-ACC-040): select stores the profile on the refresh token and issues a token
     * with profileId; a refresh with that refresh token keeps it; a used or foreign refresh token
     * is 401.
     * Sends: with two profiles, login (refresh token R); POST .../{kid}/select {"refreshToken":R};
     * POST /api/v1/auth/refresh {R}; select again with R (now used); select with other_user's
     * refresh token.
     * Expects: 200 {token, expiresIn} whose token has profileId = kid; the refreshed access
     * token has profileId = kid; 401 for the used R; 401 for the foreign token.
     */
    @Test
    void select_putsProfileInToken_refreshKeepsIt_usedOrForeign401() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        long kidId = createProfile(accountId, accessToken(loginBody(EMAIL)), "Kid", "avatar-3");
        String login = loginBody(EMAIL);
        String access = accessToken(login);
        String refresh = JsonPath.read(login, "$.refreshToken");

        String selectBody = mockMvc.perform(post(profilesPath(accountId) + "/" + kidId + "/select")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content(refreshJson(refresh)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value(notNullValue()))
                .andExpect(jsonPath("$.expiresIn").value(notNullValue()))
                .andReturn().getResponse().getContentAsString();
        String selected = JsonPath.read(selectBody, "$.token");
        assertEquals(kidId, ((Number) claims(selected).get("profileId")).longValue());

        String refreshed = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON).content(refreshJson(refresh)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Object refreshedProfile = claims(JsonPath.read(refreshed, "$.accessToken")).get("profileId");
        assertInstanceOf(Number.class, refreshedProfile, "the refreshed token keeps profileId");
        assertEquals(kidId, ((Number) refreshedProfile).longValue());

        // R was used by the refresh above, so it can no longer select.
        mockMvc.perform(post(profilesPath(accountId) + "/" + kidId + "/select")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content(refreshJson(refresh)))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        // Another account's live refresh token is refused too.
        registerUser(OTHER_USERNAME, OTHER_EMAIL);
        String foreign = JsonPath.read(loginBody(OTHER_EMAIL), "$.refreshToken");
        mockMvc.perform(post(profilesPath(accountId) + "/" + kidId + "/select")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content(refreshJson(foreign)))
                .andDo(print())
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ AC-8 /me

    /**
     * Rule AC-8 (SPEC-R2 4.4): GET /api/users/me adds selectedProfileId and profileCount.
     * Sends: with two profiles, login, select the kid, GET /api/users/me with the selected token.
     * Expects: 200 with selectedProfileId = kid and profileCount 2.
     */
    @Test
    void me_hasSelectedProfileId_andProfileCount() throws Exception {
        long accountId = registerUser(USERNAME, EMAIL);
        long kidId = createProfile(accountId, accessToken(loginBody(EMAIL)), "Kid", "avatar-3");
        String login = loginBody(EMAIL);
        String refresh = JsonPath.read(login, "$.refreshToken");

        String selectBody = mockMvc.perform(post(profilesPath(accountId) + "/" + kidId + "/select")
                        .header("Authorization", "Bearer " + accessToken(login))
                        .contentType(MediaType.APPLICATION_JSON).content(refreshJson(refresh)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String selected = JsonPath.read(selectBody, "$.token");

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + selected))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedProfileId").value(kidId))
                .andExpect(jsonPath("$.profileCount").value(2));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Registers a user (region US) and checks that it worked.
     *
     * @return the new account's id
     */
    private long registerUser(String username, String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"email\":\"" + email
                                + "\",\"password\":\"" + PASSWORD + "\",\"region\":\"US\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    /** @return the JSON body of a successful login of the account with this email */
    private String loginBody(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return the access token of a login body */
    private static String accessToken(String loginBody) {
        return JsonPath.read(loginBody, "$.accessToken");
    }

    /**
     * Creates a profile and checks it was 201.
     *
     * @return the new profile's id
     */
    private long createProfile(long accountId, String token, String name, String avatarId) throws Exception {
        String body = mockMvc.perform(post(profilesPath(accountId)).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profileJson(name, avatarId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.profileId")).longValue();
    }

    /**
     * Reads a token's claims: the middle part of "header.payload.signature" is Base64URL JSON.
     * (Reading is enough here; the signature is checked by the app on every request.)
     *
     * @return the claims as a map
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> claims(String token) {
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        return jsonMapper.readValue(payload, Map.class);
    }

    /** @return the profiles path of an account */
    private static String profilesPath(long accountId) {
        return "/api/v1/accounts/" + accountId + "/profiles";
    }

    /** @return a profile request body as JSON text */
    private static String profileJson(String name, String avatarId) {
        return "{\"name\":\"" + name + "\",\"avatarId\":\"" + avatarId + "\"}";
    }

    /** @return a refresh or select request body as JSON text */
    private static String refreshJson(String refreshToken) {
        return "{\"refreshToken\":\"" + refreshToken + "\"}";
    }
}
