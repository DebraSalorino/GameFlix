package com.gameflix.auth;

import com.gameflix.auth.dto.ProfileRequest;
import com.gameflix.auth.dto.ProfileResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ProfileService} (run 09-profiles-api, spec.md AC-2 to AC-5 and the
 * {@code singleProfileId} rule behind AC-6; docs/SPEC-R2.md section 4.4; REQ-ACC-032 to 037).
 *
 * <p>Where it sits: {@code ProfileController} calls this service for
 * {@code /api/v1/accounts/{accountId}/profiles}, and {@code AuthService.login} asks it whether the
 * account has exactly one profile. Here it is called directly, with Mockito stand-ins for the two
 * repositories, the refresh-token service, the token service and the audit service. No Spring, no
 * database. "Now" comes from a fixed {@link Clock}.
 *
 * <p>Account 7 ({@code debra_s}) is the account in every test; caller 8 is another user.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class ProfileServiceTest {

    /** The moment every test runs at. */
    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    private static final String FORBIDDEN = "This account belongs to another user";
    private static final String BAD_NAME = "A profile name must be 1 to 30 characters";
    private static final String BAD_AVATAR = "Choose one of the avatars avatar-1 to avatar-8";
    private static final String TOO_MANY = "An account can have up to five profiles";
    private static final String LAST_ONE = "You cannot delete your last profile";

    // @Mock: Mockito builds a stand-in for this type that does only what a test tells it to.
    @Mock
    private ProfileRepository profileRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private TokenService tokenService;

    @Mock
    private AuditService auditService;

    // Run 14: the Catalog client that deletes a profile's library before the profile itself.
    @Mock
    private CatalogClient catalogClient;

    private ProfileService service;

    /** The account (id 7). */
    private User user;

    /** The profile a save hands back, so a test can look at what was stored. */
    private final AtomicReference<Profile> saved = new AtomicReference<>();

    /**
     * Runs before every test: builds account 7, lets the repository find it (also with the row
     * lock the service takes before counting), and makes a save hand back the profile with id 41.
     * The stubs are lenient because not every test uses each of them.
     *
     * @throws Exception if an id cannot be set by reflection
     */
    @BeforeEach
    void setUp() throws Exception {
        user = new User("debra_s", "debra@example.test", "HASH", "US", Role.USER);
        setId(user, 7L);
        lenient().when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        lenient().when(userRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(user));

        // save and saveAndFlush hand back what they were given with id 41, as the database would.
        lenient().when(profileRepository.save(any(Profile.class))).thenAnswer(invocation -> storeAs41(invocation.getArgument(0)));
        lenient().when(profileRepository.saveAndFlush(any(Profile.class))).thenAnswer(invocation -> storeAs41(invocation.getArgument(0)));

        service = new ProfileService(profileRepository, userRepository, refreshTokenService, tokenService, auditService,
                Clock.fixed(T0, ZoneOffset.UTC), catalogClient);
    }

    // ------------------------------------------------------------------ AC-2 create

    /**
     * Rule AC-2 (REQ-ACC-032): an account has at most five profiles.
     * Sends: create(7, 7, {"Kid", "avatar-3"}) when the account already has five.
     * Expects: ProfileException 409 "An account can have up to five profiles"; nothing saved.
     */
    @Test
    void create_sixthProfile_refused409_nothingSaved() {
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(5L);

        ProfileException error = assertThrows(ProfileException.class,
                () -> service.create(7L, 7L, new ProfileRequest("Kid", "avatar-3")));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals(TOO_MANY, error.getMessage());
        verify(profileRepository, never()).save(any(Profile.class));
        verify(profileRepository, never()).saveAndFlush(any(Profile.class));
    }

    /**
     * Rule AC-2: a name is trimmed before it is stored.
     * Sends: create(7, 7, {"  Kid  ", "avatar-3"}) when the account has one profile.
     * Expects: the stored profile belongs to account 7 with name "Kid" and avatar-3; the response
     * is profileId 41, "Kid", "avatar-3".
     */
    @Test
    void create_trimsName_andStoresProfile() {
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(1L);

        ProfileResponse response = service.create(7L, 7L, new ProfileRequest("  Kid  ", "avatar-3"));

        assertEquals(7L, saved.get().getUserId());
        assertEquals("Kid", saved.get().getName());
        assertEquals("avatar-3", saved.get().getAvatarId());
        assertEquals(41L, response.profileId());
        assertEquals("Kid", response.name());
        assertEquals("avatar-3", response.avatarId());
    }

    /**
     * Rule AC-2: avatars are only avatar-1 to avatar-8.
     * Sends: create(7, 7, {"Kid", "avatar-99"}).
     * Expects: ProfileException 400 "Choose one of the avatars avatar-1 to avatar-8"; nothing saved.
     */
    @Test
    void create_unknownAvatar_refused400() {
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(1L);

        ProfileException error = assertThrows(ProfileException.class,
                () -> service.create(7L, 7L, new ProfileRequest("Kid", "avatar-99")));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals(BAD_AVATAR, error.getMessage());
        verify(profileRepository, never()).save(any(Profile.class));
    }

    /**
     * Rule AC-2: a name is 1 to 30 characters after trimming (two requests).
     * Sends: create with a 31-character name; create with "   " (empty after trimming).
     * Expects: both ProfileException 400 "A profile name must be 1 to 30 characters"; nothing saved.
     */
    @Test
    void create_nameTooLongOrBlank_refused400() {
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(1L);
        String thirtyOne = "a".repeat(31);

        ProfileException tooLong = assertThrows(ProfileException.class,
                () -> service.create(7L, 7L, new ProfileRequest(thirtyOne, "avatar-3")));
        ProfileException blank = assertThrows(ProfileException.class,
                () -> service.create(7L, 7L, new ProfileRequest("   ", "avatar-3")));

        assertEquals(HttpStatus.BAD_REQUEST, tooLong.getStatus());
        assertEquals(BAD_NAME, tooLong.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, blank.getStatus());
        assertEquals(BAD_NAME, blank.getMessage());
        verify(profileRepository, never()).save(any(Profile.class));
    }

    // ------------------------------------------------------------------ AC-3 update

    /**
     * Rule AC-3 (D-13 reading of REQ-ACC-034): a rename changes the name and avatar of the same
     * profile; nothing is deleted.
     * Sends: update(7, 7, 41, {"Kiddo", "avatar-3"}) where profile 41 is "Kid" with avatar-2.
     * Expects: response profileId 41, "Kiddo", "avatar-3"; the stored object now has the new
     * values; no delete call on the repository.
     *
     * @throws Exception if the profile id cannot be set by reflection
     */
    @Test
    void update_renamesAndChangesAvatar_keepsId() throws Exception {
        Profile kid = profile(41L, "Kid", "avatar-2");
        when(profileRepository.findByIdAndUserId(41L, 7L)).thenReturn(Optional.of(kid));

        ProfileResponse response = service.update(7L, 7L, 41L, new ProfileRequest("Kiddo", "avatar-3"));

        assertEquals(41L, response.profileId());
        assertEquals("Kiddo", response.name());
        assertEquals("avatar-3", response.avatarId());
        assertEquals(41L, kid.getId());
        assertEquals("Kiddo", kid.getName());
        assertEquals("avatar-3", kid.getAvatarId());
        assertFalse(anyDeleteCalled(), "a rename must not delete anything");
    }

    // ------------------------------------------------------------------ AC-4 delete

    /**
     * Rule AC-4 (REQ-ACC-035): every account keeps at least one profile.
     * Sends: delete(7, 7, "USER", 40) when profile 40 is the account's only profile.
     * Expects: ProfileException 409 "You cannot delete your last profile"; no delete call.
     *
     * @throws Exception if the profile id cannot be set by reflection
     */
    @Test
    void delete_lastProfile_refused409_nothingDeleted() throws Exception {
        Profile only = profile(40L, "debra_s", "avatar-1");
        lenient().when(profileRepository.findByIdAndUserId(40L, 7L)).thenReturn(Optional.of(only));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(1L);

        ProfileException error = assertThrows(ProfileException.class,
                () -> service.delete(7L, 7L, "USER", 40L, "T"));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals(LAST_ONE, error.getMessage());
        assertFalse(anyDeleteCalled(), "the last profile must not be deleted");
    }

    /**
     * Rule AC-4: deleting a profile deletes it, writes a PROFILE_DELETED audit row and clears it
     * from every refresh token that had selected it.
     * Sends: delete(7, 7, "USER", 41) when the account has two profiles and 41 is "Kid".
     * Expects: a delete call on the repository; audit record(actor user 7, "PROFILE_DELETED",
     * "PROFILE", "41", SUCCESS, before {"name":"Kid"}, ...); clearSelectedProfile(7, 41).
     *
     * @throws Exception if the profile id cannot be set by reflection
     */
    @Test
    void delete_secondProfile_deletes_audits_clearsSelection() throws Exception {
        Profile kid = profile(41L, "Kid", "avatar-3");
        lenient().when(profileRepository.findByIdAndUserId(41L, 7L)).thenReturn(Optional.of(kid));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(2L);

        service.delete(7L, 7L, "USER", 41L, "T");

        assertTrue(anyDeleteCalled(), "the profile must be deleted");
        verify(refreshTokenService).clearSelectedProfile(7L, 41L);

        ArgumentCaptor<AuditActor> actor = ArgumentCaptor.forClass(AuditActor.class);
        ArgumentCaptor<Map<String, Object>> before = mapCaptor();
        verify(auditService).record(actor.capture(), eq("PROFILE_DELETED"), eq("PROFILE"), eq("41"),
                eq(AuditOutcome.SUCCESS), before.capture(), any());
        assertEquals(7L, actor.getValue().userId());
        assertEquals("Kid", before.getValue().get("name"));
    }

    // ------------------------------------------------------------------ run 14: library first

    /**
     * Run 14 (spec.md AC-4; idea.md "Behavior" 5; REQ-ACC-035). Rule: deleting a profile first
     * asks Catalog to delete its library, with the user's own token, and only then deletes the
     * profile.
     * Sends: delete(7, 7, "USER", 41, "T") when the account has two profiles and 41 is "Kid".
     * Expects: catalogClient.deleteProfileLibrary("T", 41) called before
     * refreshTokenService.clearSelectedProfile(7, 41) and before profileRepository.delete(kid).
     *
     * @throws Exception if the profile id cannot be set by reflection
     */
    @Test
    void delete_callsCatalogFirst_withTheUsersToken() throws Exception {
        Profile kid = profile(41L, "Kid", "avatar-3");
        lenient().when(profileRepository.findByIdAndUserId(41L, 7L)).thenReturn(Optional.of(kid));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(2L);

        service.delete(7L, 7L, "USER", 41L, "T");

        InOrder order = inOrder(catalogClient, refreshTokenService, profileRepository);
        order.verify(catalogClient).deleteProfileLibrary("T", 41L);
        order.verify(refreshTokenService).clearSelectedProfile(7L, 41L);
        order.verify(profileRepository).delete(kid);
    }

    /**
     * Run 14 (spec.md AC-4; idea.md "Behavior" 5). Rule: when Catalog cannot delete the library,
     * nothing is deleted in Auth: the profile, its sign-ins and the audit log stay as they were.
     * Sends: delete(7, 7, "USER", 41, "T") when deleteProfileLibrary throws
     * CatalogUnavailableException.
     * Expects: CatalogUnavailableException propagates; no profile delete, no
     * clearSelectedProfile, no audit record.
     *
     * @throws Exception if the profile id cannot be set by reflection
     */
    @Test
    void delete_catalogUnavailable_deletesNothing() throws Exception {
        Profile kid = profile(41L, "Kid", "avatar-3");
        lenient().when(profileRepository.findByIdAndUserId(41L, 7L)).thenReturn(Optional.of(kid));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(2L);
        doThrow(new CatalogUnavailableException()).when(catalogClient).deleteProfileLibrary("T", 41L);

        assertThrows(CatalogUnavailableException.class, () -> service.delete(7L, 7L, "USER", 41L, "T"));

        assertFalse(anyDeleteCalled(), "the profile must stay when Catalog fails");
        verify(refreshTokenService, never()).clearSelectedProfile(any(), any());
        verifyNoInteractions(auditService);
    }

    /**
     * Run 14 (spec.md contract, ProfileService.delete). Rule: the last-profile check comes before
     * Catalog, so a refused delete never touches the library.
     * Sends: delete(7, 7, "USER", 40, "T") when profile 40 is the account's only profile.
     * Expects: ProfileException 409; Catalog never called.
     *
     * @throws Exception if the profile id cannot be set by reflection
     */
    @Test
    void delete_lastProfile_doesNotCallCatalog() throws Exception {
        Profile only = profile(40L, "debra_s", "avatar-1");
        lenient().when(profileRepository.findByIdAndUserId(40L, 7L)).thenReturn(Optional.of(only));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(1L);

        ProfileException error = assertThrows(ProfileException.class,
                () -> service.delete(7L, 7L, "USER", 40L, "T"));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        verifyNoInteractions(catalogClient);
    }

    /**
     * Run 14 (spec.md contract, ProfileService.delete). Rule: the own-account check comes before
     * Catalog, so another user can never trigger a library delete.
     * Sends: delete(7, 8, "USER", 41, "T"): caller 8 on account 7.
     * Expects: ProfileException 403; Catalog never called.
     */
    @Test
    void delete_otherAccount_doesNotCallCatalog() {
        ProfileException error = assertThrows(ProfileException.class,
                () -> service.delete(7L, 8L, "USER", 41L, "T"));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatus());
        verifyNoInteractions(catalogClient);
    }

    // ------------------------------------------------------------------ AC-5 ownership

    /**
     * Rule AC-5 (REQ-ACC-036): only the account itself may use its profiles (three requests).
     * Sends: as caller 8 with role USER on account 7: list, create and delete.
     * Expects: each ProfileException 403 "This account belongs to another user"; nothing saved
     * or deleted.
     */
    @Test
    void otherCaller_onAccount7_refused403() {
        ProfileException onList = assertThrows(ProfileException.class, () -> service.list(7L, 8L, "USER"));
        ProfileException onCreate = assertThrows(ProfileException.class,
                () -> service.create(7L, 8L, new ProfileRequest("Kid", "avatar-3")));
        ProfileException onDelete = assertThrows(ProfileException.class,
                () -> service.delete(7L, 8L, "USER", 41L, "T"));

        for (ProfileException error : List.of(onList, onCreate, onDelete)) {
            assertEquals(HttpStatus.FORBIDDEN, error.getStatus());
            assertEquals(FORBIDDEN, error.getMessage());
        }
        verify(profileRepository, never()).save(any(Profile.class));
        assertFalse(anyDeleteCalled(), "another user's request must not delete anything");
    }

    /**
     * Rule AC-5: an ADMIN may list another account's profiles.
     * Sends: list(7, 99, "ADMIN") when account 7 has profiles 40 "debra_s" and 41 "Kid".
     * Expects: two entries, 40 then 41, with their names.
     *
     * @throws Exception if a profile id cannot be set by reflection
     */
    @Test
    void admin_mayListAnotherAccount() throws Exception {
        when(profileRepository.findByUserIdOrderByIdAsc(7L))
                .thenReturn(List.of(profile(40L, "debra_s", "avatar-1"), profile(41L, "Kid", "avatar-3")));

        List<ProfileResponse> result = service.list(7L, 99L, "ADMIN");

        assertEquals(2, result.size());
        assertEquals(40L, result.get(0).profileId());
        assertEquals("debra_s", result.get(0).name());
        assertEquals(41L, result.get(1).profileId());
        assertEquals("Kid", result.get(1).name());
    }

    // ------------------------------------------------------------------ AC-6 singleProfileId

    /**
     * Rule AC-6 (REQ-ACC-039): the login token carries a profile only when there is exactly one.
     * Sends: singleProfileId(7) with one profile (40), then with two (40 and 41).
     * Expects: 40, then null.
     *
     * @throws Exception if a profile id cannot be set by reflection
     */
    @Test
    void singleProfileId_oneProfile_returnsIt_twoProfiles_returnsNull() throws Exception {
        Profile first = profile(40L, "debra_s", "avatar-1");
        lenient().when(profileRepository.findByUserIdOrderByIdAsc(7L)).thenReturn(List.of(first));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(1L);

        assertEquals(40L, service.singleProfileId(7L));

        lenient().when(profileRepository.findByUserIdOrderByIdAsc(7L))
                .thenReturn(List.of(first, profile(41L, "Kid", "avatar-3")));
        lenient().when(profileRepository.countByUserId(7L)).thenReturn(2L);

        assertNull(service.singleProfileId(7L));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Builds a profile of account 7 with the given id, as the database would hand it back.
     *
     * @param id       the profile id
     * @param name     its name
     * @param avatarId its avatar
     * @return the profile
     * @throws Exception if the id cannot be set by reflection
     */
    private static Profile profile(Long id, String name, String avatarId) throws Exception {
        Profile profile = new Profile(7L, name, avatarId, T0);
        setField(Profile.class, profile, id);
        return profile;
    }

    /**
     * What the fake save does: gives the profile id 41 and remembers it.
     *
     * @param profile the profile the service saved
     * @return the same profile, now with id 41
     * @throws Exception if the id cannot be set by reflection
     */
    private Profile storeAs41(Profile profile) throws Exception {
        setField(Profile.class, profile, 41L);
        saved.set(profile);
        return profile;
    }

    /**
     * Whether the service called any delete method of the profile repository (delete,
     * deleteById, deleteAll...), so the tests do not depend on which one it uses.
     *
     * @return true if a delete method was called
     */
    private boolean anyDeleteCalled() {
        return mockingDetails(profileRepository).getInvocations().stream()
                .anyMatch(invocation -> invocation.getMethod().getName().startsWith("delete"));
    }

    /**
     * Sets the private {@code id} field of a user, which normally only the database fills in.
     *
     * @param target the user
     * @param id     the id to give it
     * @throws Exception if the field does not exist or cannot be opened
     */
    private static void setId(User target, Long id) throws Exception {
        setField(User.class, target, id);
    }

    /**
     * Sets the private {@code id} field of an entity.
     *
     * @param type   the entity class that declares the field
     * @param target the object to change
     * @param id     the id to give it
     * @throws Exception if the field does not exist or cannot be opened
     */
    private static void setField(Class<?> type, Object target, Long id) throws Exception {
        Field idField = type.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(target, id);
    }

    /**
     * A captor for the audit maps. Java cannot write {@code Map<String, Object>.class}, so the
     * plain {@code Map.class} is cast once here.
     *
     * @return a new captor
     */
    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> mapCaptor() {
        return ArgumentCaptor.forClass((Class<Map<String, Object>>) (Class<?>) Map.class);
    }
}
