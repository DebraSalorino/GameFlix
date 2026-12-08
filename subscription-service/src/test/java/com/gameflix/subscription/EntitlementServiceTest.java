package com.gameflix.subscription;

import com.gameflix.subscription.dto.ActiveSessionResponse;
import com.gameflix.subscription.dto.CatalogAccessRules;
import com.gameflix.subscription.dto.HeartbeatResponse;
import com.gameflix.subscription.dto.StartedSessionResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the access decision in {@link EntitlementService} (docs/SPEC.md section 7,
 * "Tests"; M-05, M-09): one test per reason code, one for the grant, one for Catalog unreachable
 * (edge case), and one showing a stale session does not count toward the limit.
 *
 * <p>{@link CatalogClient} and the repositories are Mockito mocks and the clock is fixed, so no
 * MySQL, no Catalog and no network are needed.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class EntitlementServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The stale window, as in application.properties (180 seconds, D-21).
    private static final long STALE_SECONDS = 180;

    // The Authorization header the controller would forward; its value does not matter to mocks.
    private static final String AUTH_HEADER = "Bearer test-token";

    // The game the tests ask to play.
    private static final Long GAME_ID = 5L;

    // Run 18 fixture change: a start now needs a selected profile (SPEC-R2 7.6), so the users
    // below carry profile 7, and starts send this device description.
    private static final Long PROFILE_ID = 7L;
    private static final String DEVICE = "Chrome on macOS";

    // The session id the run 18 heartbeat tests use.
    private static final Long SESSION_ID = 7L;

    // A signed-in user in the US, as SecurityConfig would build it from a token.
    private static final CurrentUser US_USER = new CurrentUser(42L, "USER", "US", PROFILE_ID);

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private CatalogClient catalogClient;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private PlaySessionRepository playSessionRepository;

    // Run 19 fixture change: the constructor gains EntitlementOverrideRepository, last. An
    // unstubbed mock answers false to existsBy..., so no other test sees an override.
    @Mock
    private EntitlementOverrideRepository entitlementOverrideRepository;

    private EntitlementService entitlementService;

    /** Builds the real service with the mocks and a clock that always says {@link #NOW}. */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        entitlementService = new EntitlementService(catalogClient, subscriptionRepository, planRepository,
                playSessionRepository, fixedClock, STALE_SECONDS, entitlementOverrideRepository,
                // Run 34 fixture change: the constructor gains RegionCurrencyRepository, last.
                mock(RegionCurrencyRepository.class));
    }

    /**
     * Condition 1, NO_SUBSCRIPTION: the user has no ACTIVE subscription.
     * Sends: a play request for a tier-1 game; the repository finds no subscription.
     * Expects: PlayDeniedException NO_SUBSCRIPTION "Subscribe to play this game."; nothing saved.
     */
    @Test
    void noSubscription_isDenied() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        // Run 15 fixture change: condition 1 now reads the user's current subscription.
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.empty());

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.NO_SUBSCRIPTION, denial.getReasonCode());
        assertEquals("Subscribe to play this game.", denial.getMessage());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Condition 2, TIER_TOO_LOW: an Essential (tier 1) plan asks for a tier-3 game.
     * Sends: a play request; the plan that includes tier 3 is Ultimate.
     * Expects: TIER_TOO_LOW with "This game is included with Ultimate. Upgrade to play."
     */
    @Test
    void tierTooLow_isDenied_namingTheRequiredPlan() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenActiveSubscription(essential());
        when(planRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(3)).thenReturn(Optional.of(ultimate()));

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.TIER_TOO_LOW, denial.getReasonCode());
        assertEquals("This game is included with Ultimate. Upgrade to play.", denial.getMessage());
    }

    /**
     * Condition 3, LICENSE_EXPIRED: the game's license ended yesterday.
     * Sends: a play request with an Ultimate plan for a tier-1 game whose licenseEnd is NOW - 1 day.
     * Expects: LICENSE_EXPIRED "This game has left the GameFlix catalog."
     */
    @Test
    void licenseExpired_isDenied() {
        CatalogAccessRules expired = new CatalogAccessRules(GAME_ID, "Old Game", 1,
                NOW.minus(Duration.ofDays(365)), NOW.minus(Duration.ofDays(1)), List.of("US", "EU", "UK"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(expired);
        givenActiveSubscription(ultimate());

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.LICENSE_EXPIRED, denial.getReasonCode());
        assertEquals("This game has left the GameFlix catalog.", denial.getMessage());
    }

    /**
     * Condition 4, REGION_BLOCKED: a user in the EU asks for a US-only game.
     * Sends: a play request from a token with region EU; the game permits only US.
     * Expects: REGION_BLOCKED "This game isn't available in your region."
     */
    @Test
    void regionBlocked_isDenied() {
        CurrentUser euUser = new CurrentUser(42L, "USER", "EU", PROFILE_ID);
        CatalogAccessRules usOnly = new CatalogAccessRules(GAME_ID, "US Game", 1,
                NOW.minus(Duration.ofDays(365)), NOW.plus(Duration.ofDays(365)), List.of("US"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(usOnly);
        givenActiveSubscription(ultimate());

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(euUser, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.REGION_BLOCKED, denial.getReasonCode());
        assertEquals("This game isn't available in your region.", denial.getMessage());
    }

    /**
     * Condition 5, SESSION_LIMIT: an Essential plan (1 session) already has one active session.
     * Sends: a play request; the user has one open session started 60 seconds ago.
     * Expects: SESSION_LIMIT with the singular message.
     */
    @Test
    void sessionLimit_isDenied() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenActiveSubscription(essential());
        PlaySession recent = new PlaySession(42L, PROFILE_ID, 9L, "Other Game", DEVICE, NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(recent));

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.SESSION_LIMIT, denial.getReasonCode());
        assertEquals("Your plan allows 1 person playing at a time. End another session to continue.", denial.getMessage());
    }

    /**
     * Grant: every condition passes.
     * Sends: a Premium (tier 2, 2 sessions) user in the US asks for a tier-2 game with no sessions.
     * Expects: a new session is saved and returned with the game's id, title and NOW as start.
     */
    @Test
    void allConditionsPass_sessionIsCreated() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of());
        // The fake repository hands back the session it was asked to save.
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER);

        assertEquals(GAME_ID, session.gameId());
        assertEquals("Test Game", session.gameTitle());
        assertEquals(NOW, session.startedAt());
        verify(playSessionRepository).save(any(PlaySession.class));
    }

    /**
     * EDGE CASE, Catalog unreachable: "never grant on missing information".
     * Sends: a play request while CatalogClient reports Catalog is down (503).
     * Expects: ApiException 503 with the spec's message; no subscription lookup and no session saved.
     */
    @Test
    void catalogUnreachable_returns503_andCreatesNothing() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenThrow(
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, CatalogClient.CATALOG_UNAVAILABLE_MESSAGE));

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        assertEquals("GameFlix cannot check access right now. Please try again.", error.getMessage());
        verifyNoInteractions(subscriptionRepository, playSessionRepository);
    }

    /**
     * A stale session does not count toward the limit (D-21, rule E-6).
     * Sends: an Essential plan (1 session) user whose only open session was last seen 181 seconds
     * ago, one second past the 180-second window.
     * Expects: access is granted and a new session is saved.
     */
    @Test
    void staleSession_doesNotCountTowardLimit() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenActiveSubscription(essential());
        PlaySession stale = new PlaySession(42L, PROFILE_ID, 9L, "Other Game", DEVICE, NOW.minusSeconds(STALE_SECONDS + 1));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(stale));
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER);

        assertEquals(GAME_ID, session.gameId());
    }

    // ------------------------------------------------- run 15: grantsAccess (rule E-3)

    /**
     * Run 15, AC-1. Rule E-3: a PENDING (unpaid) subscription grants nothing.
     * Sends: grantsAccess(a new PENDING subscription, NOW).
     * Expects: false.
     */
    @Test
    void grantsAccess_pending_isFalse() {
        assertFalse(entitlementService.grantsAccess(subscriptionTo(premium()), NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: ACTIVE grants access while the period end is ahead.
     * Sends: grantsAccess(ACTIVE with periodEnd NOW + 1 second, NOW).
     * Expects: true.
     */
    @Test
    void grantsAccess_activeBeforePeriodEnd_isTrue() {
        Subscription active = subscriptionTo(premium());
        active.activate(NOW.plusSeconds(1));

        assertTrue(entitlementService.grantsAccess(active, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: ACTIVE whose period end has passed (not yet renewed) grants nothing.
     * Sends: grantsAccess(ACTIVE with periodEnd NOW - 1 second, NOW).
     * Expects: false.
     */
    @Test
    void grantsAccess_activeAfterPeriodEnd_isFalse() {
        Subscription active = subscriptionTo(premium());
        active.activate(NOW.minusSeconds(1));

        assertFalse(entitlementService.grantsAccess(active, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: GRACE grants access for 7 days after grace_started_at.
     * Sends: grantsAccess(GRACE started 6 days before NOW, period end at the grace start, NOW).
     * Expects: true (the passed period end does not matter in GRACE).
     */
    @Test
    void grantsAccess_graceAtSixDays_isTrue() {
        Subscription grace = subscriptionTo(premium());
        Instant graceStart = NOW.minus(Duration.ofDays(6));
        grace.activate(graceStart);
        grace.startGrace(graceStart);

        assertTrue(entitlementService.grantsAccess(grace, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: GRACE stops granting once 7 days have passed.
     * Sends: grantsAccess(GRACE started 8 days before NOW, NOW).
     * Expects: false.
     */
    @Test
    void grantsAccess_graceAtEightDays_isFalse() {
        Subscription grace = subscriptionTo(premium());
        Instant graceStart = NOW.minus(Duration.ofDays(8));
        grace.activate(graceStart);
        grace.startGrace(graceStart);

        assertFalse(entitlementService.grantsAccess(grace, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: PAST_DUE (grace ran out) grants nothing, even with a period end ahead.
     * Sends: grantsAccess(PAST_DUE with periodEnd NOW + 30 days, NOW). The contract has no method
     * that sets PAST_DUE yet (run 16 adds the job), so the test sets the status field directly.
     * Expects: false.
     */
    @Test
    void grantsAccess_pastDue_isFalse() {
        Subscription pastDue = subscriptionTo(premium());
        pastDue.activate(NOW.plus(Duration.ofDays(30)));
        ReflectionTestUtils.setField(pastDue, "status", SubscriptionStatus.PAST_DUE);

        assertFalse(entitlementService.grantsAccess(pastDue, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: CANCELED keeps access until period_end; the second before it counts.
     * Sends: grantsAccess(CANCELED yesterday, periodEnd NOW + 1 second, NOW).
     * Expects: true.
     */
    @Test
    void grantsAccess_canceledOneSecondBeforePeriodEnd_isTrue() {
        Subscription canceled = canceledEndingAt(NOW.plusSeconds(1));

        assertTrue(entitlementService.grantsAccess(canceled, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: CANCELED access ends at period_end; the second after it is refused.
     * Sends: grantsAccess(CANCELED, periodEnd NOW - 1 second, NOW).
     * Expects: false.
     */
    @Test
    void grantsAccess_canceledOneSecondAfterPeriodEnd_isFalse() {
        Subscription canceled = canceledEndingAt(NOW.minusSeconds(1));

        assertFalse(entitlementService.grantsAccess(canceled, NOW));
    }

    /**
     * Run 15, AC-1. EDGE CASE. Rule E-3 says "before period_end", so exactly at it is refused.
     * Sends: grantsAccess(CANCELED, periodEnd = NOW, NOW).
     * Expects: false.
     */
    @Test
    void grantsAccess_canceledExactlyAtPeriodEnd_isFalse() {
        Subscription canceled = canceledEndingAt(NOW);

        assertFalse(entitlementService.grantsAccess(canceled, NOW));
    }

    /**
     * Run 15, AC-1. Rule E-3: EXPIRED grants nothing, even with a period end ahead.
     * Sends: grantsAccess(EXPIRED with periodEnd NOW + 30 days, NOW). Nothing sets EXPIRED until
     * run 16, so the test sets the status field directly.
     * Expects: false.
     */
    @Test
    void grantsAccess_expired_isFalse() {
        Subscription expired = subscriptionTo(premium());
        expired.activate(NOW.plus(Duration.ofDays(30)));
        ReflectionTestUtils.setField(expired, "status", SubscriptionStatus.EXPIRED);

        assertFalse(entitlementService.grantsAccess(expired, NOW));
    }

    /**
     * Run 15, AC-1. EDGE CASE. Rule E-3: no subscription at all grants nothing.
     * Sends: grantsAccess(null, NOW).
     * Expects: false (no exception).
     */
    @Test
    void grantsAccess_null_isFalse() {
        assertFalse(entitlementService.grantsAccess(null, NOW));
    }

    /**
     * Run 15, AC-4 (idea.md: a play request on Dec 20 is still granted). Rule: a CANCELED
     * subscription keeps access until period_end.
     * Sends: on 2026-12-20 a Premium user (CANCELED on Dec 8, periodEnd 2026-12-31) asks for a
     * tier-2 game with no open sessions.
     * Expects: a session is saved and returned.
     */
    @Test
    void canceledBeforePeriodEnd_playIsGranted() {
        Instant dec20 = Instant.parse("2026-12-20T12:00:00Z");
        EntitlementService onDec20 = serviceAt(dec20);
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenCurrentSubscription(canceledEndingAt(Instant.parse("2026-12-31T00:00:00Z")));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of());
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = onDec20.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER);

        assertEquals(GAME_ID, session.gameId());
        assertEquals(dec20, session.startedAt());
    }

    /**
     * Run 15, AC-4 (idea.md: on Jan 1 it is denied with NO_SUBSCRIPTION). Rule: once period_end
     * has passed, a CANCELED subscription no longer grants play.
     * Sends: on 2027-01-01 the same user (CANCELED, periodEnd 2026-12-31) asks for a tier-2 game.
     * Expects: PlayDeniedException NO_SUBSCRIPTION "Subscribe to play this game."; nothing saved.
     */
    @Test
    void canceledAfterPeriodEnd_playIsDenied_noSubscription() {
        EntitlementService onJan1 = serviceAt(Instant.parse("2027-01-01T12:00:00Z"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenCurrentSubscription(canceledEndingAt(Instant.parse("2026-12-31T00:00:00Z")));

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> onJan1.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.NO_SUBSCRIPTION, denial.getReasonCode());
        assertEquals("Subscribe to play this game.", denial.getMessage());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param tierRank the game's tier
     * @return rules for "Test Game": licensed from a year ago to a year ahead, in US, EU and UK
     */
    private static CatalogAccessRules openRules(int tierRank) {
        return new CatalogAccessRules(GAME_ID, "Test Game", tierRank,
                NOW.minus(Duration.ofDays(365)), NOW.plus(Duration.ofDays(365)), List.of("US", "EU", "UK"));
    }

    /** Makes the repository return an ACTIVE subscription to this plan that ends in 30 days. */
    private void givenActiveSubscription(Plan plan) {
        Subscription subscription = new Subscription(42L, plan, BillingInterval.MONTHLY, "USD",
                NOW.minus(Duration.ofDays(1)), "2026-12", NOW.minus(Duration.ofDays(1)));
        subscription.activate(NOW.plus(Duration.ofDays(30)));
        givenCurrentSubscription(subscription);
    }

    /**
     * Makes the repository return this subscription as the user's current one (run 15 fixture
     * change: condition 1 reads findFirstByUserIdAndStatusInOrderByIdDesc).
     */
    private void givenCurrentSubscription(Subscription subscription) {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(subscription));
    }

    /** @return a PENDING MONTHLY subscription of user 42 to this plan, created a day before NOW */
    private static Subscription subscriptionTo(Plan plan) {
        return new Subscription(42L, plan, BillingInterval.MONTHLY, "USD",
                NOW.minus(Duration.ofDays(1)), "2026-12", NOW.minus(Duration.ofDays(1)));
    }

    /** @return a Premium subscription that was paid, then canceled on Dec 8, with this period end */
    private static Subscription canceledEndingAt(Instant periodEnd) {
        Subscription subscription = subscriptionTo(premium());
        subscription.activate(periodEnd);
        subscription.cancel(Instant.parse("2026-12-08T09:00:00Z"));
        return subscription;
    }

    /** @return the real service with this test's mocks and a clock fixed at the given moment */
    private EntitlementService serviceAt(Instant now) {
        return new EntitlementService(catalogClient, subscriptionRepository, planRepository,
                playSessionRepository, Clock.fixed(now, ZoneOffset.UTC), STALE_SECONDS, entitlementOverrideRepository,
                mock(RegionCurrencyRepository.class));
    }

    /** @return the seeded Essential plan: tier 1, 1 session */
    private static Plan essential() {
        return new Plan("Essential", 1, 1, new BigDecimal("9.99"), new BigDecimal("99.99"));
    }

    /** @return the seeded Premium plan: tier 2, 2 sessions */
    private static Plan premium() {
        return new Plan("Premium", 2, 2, new BigDecimal("14.99"), new BigDecimal("149.99"));
    }

    /** @return the seeded Ultimate plan: tier 3, 3 sessions */
    private static Plan ultimate() {
        return new Plan("Ultimate", 3, 3, new BigDecimal("19.99"), new BigDecimal("199.99"));
    }

    /**
     * Run 15 review. Rule E-3: GRACE ends exactly 7 days after it started (the end itself excluded).
     * Sends: grantsAccess(GRACE started exactly 7 days before NOW, NOW).
     * Expects: false.
     */
    @Test
    void grantsAccess_graceExactlySevenDays_isFalse() {
        Subscription grace = subscriptionTo(premium());
        Instant graceStart = NOW.minus(Duration.ofDays(7));
        grace.activate(graceStart);
        grace.startGrace(graceStart);

        assertFalse(entitlementService.grantsAccess(grace, NOW));
    }

    /**
     * Run 15 review. Rule E-3: missing dates never grant access.
     * Sends: grantsAccess for an ACTIVE subscription with no periodEnd, a CANCELED one with no
     * periodEnd, and a GRACE one with no graceStartedAt (statuses set directly, as no method makes
     * these states).
     * Expects: false each time.
     */
    @Test
    void grantsAccess_missingDates_isFalse() {
        Subscription activeNoEnd = subscriptionTo(premium());
        ReflectionTestUtils.setField(activeNoEnd, "status", SubscriptionStatus.ACTIVE);
        Subscription canceledNoEnd = subscriptionTo(premium());
        canceledNoEnd.cancel(NOW);
        Subscription graceNoStart = subscriptionTo(premium());
        ReflectionTestUtils.setField(graceNoStart, "status", SubscriptionStatus.GRACE);

        assertFalse(entitlementService.grantsAccess(activeNoEnd, NOW));
        assertFalse(entitlementService.grantsAccess(canceledNoEnd, NOW));
        assertFalse(entitlementService.grantsAccess(graceNoStart, NOW));
    }

    // ------------------------------------------- run 18: start needs a profile, records device

    /**
     * Run 18, AC-2 (idea.md "Done when" 5). Rule (SPEC-R2 7.6): a start without profileId in the
     * token is refused before Catalog is asked.
     * Sends: startSession for a US user whose token has no profileId.
     * Expects: ApiException 409 "Choose a profile first"; Catalog never called; nothing saved.
     */
    @Test
    void start_withoutProfile_is409_andCatalogIsNeverCalled() {
        CurrentUser noProfile = new CurrentUser(42L, "USER", "US");

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.startSession(noProfile, GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("Choose a profile first", error.getMessage());
        verifyNoInteractions(catalogClient);
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 18, AC-2. Rule (SPEC-R2 7.6, REQ-CAT-008): the session stores the profile and device,
     * the answer carries heartbeatIntervalSeconds 60, and play history is recorded after the save.
     * Sends: a Premium user with profile 7 starts game 5 from "Chrome on macOS"; no open sessions.
     * Expects: the saved session has profileId 7 and device "Chrome on macOS"; the response has
     * heartbeatIntervalSeconds 60; catalogClient.recordPlay(5, header) is called after the save.
     */
    @Test
    void start_storesProfileAndDevice_andRecordsPlayAfterTheSave() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of());
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER);

        ArgumentCaptor<PlaySession> saved = ArgumentCaptor.forClass(PlaySession.class);
        InOrder order = inOrder(playSessionRepository, catalogClient);
        order.verify(playSessionRepository).save(saved.capture());
        order.verify(catalogClient).recordPlay(GAME_ID, AUTH_HEADER);
        assertEquals(PROFILE_ID, saved.getValue().getProfileId());
        assertEquals(DEVICE, saved.getValue().getDevice());
        assertEquals(60, session.heartbeatIntervalSeconds());
    }

    /**
     * Run 18, AC-2 (idea.md "Done when" 3). EDGE CASE. Rule (SPEC-R2 7.6): a play-history failure
     * is logged and does not fail the grant.
     * Sends: a granted start while catalogClient.recordPlay throws ApiException 503.
     * Expects: no exception; the started session is returned (game 5, started NOW).
     */
    @Test
    void start_whenPlayHistoryFails_stillReturnsTheSession() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of());
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Catalog down"))
                .when(catalogClient).recordPlay(GAME_ID, AUTH_HEADER);

        StartedSessionResponse session = entitlementService.startSession(US_USER, GAME_ID, DEVICE, AUTH_HEADER);

        assertEquals(GAME_ID, session.gameId());
        assertEquals(NOW, session.startedAt());
    }

    // ------------------------------------------------------------- run 18: heartbeat (AC-1)

    /**
     * Run 18, AC-1. Rule (contract): an unknown session is 404.
     * Sends: heartbeat for session 7, which the repository does not find.
     * Expects: ApiException 404 "Session not found"; Catalog never called.
     */
    @Test
    void heartbeat_unknownSession_is404() {
        when(playSessionRepository.findById(SESSION_ID)).thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("Session not found", error.getMessage());
        verifyNoInteractions(catalogClient);
    }

    /**
     * Run 18, AC-1. SECURITY. Rule (SPEC-R2 7.6, owner only): another user's session is 403.
     * Sends: heartbeat by user 42 for an open session of user 99.
     * Expects: ApiException 403 "You can only end your own sessions"; Catalog never called;
     * nothing saved.
     */
    @Test
    void heartbeat_anotherUsersSession_is403() {
        PlaySession othersSession = openSession(99L, NOW.minusSeconds(60));
        when(playSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(othersSession));

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatus());
        assertEquals("You can only end your own sessions", error.getMessage());
        verifyNoInteractions(catalogClient);
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6): an ended session answers 409.
     * Sends: heartbeat for the user's own session, ended 30 seconds ago (USER_ENDED).
     * Expects: ApiException 409 "This session has ended"; Catalog never called; nothing saved.
     */
    @Test
    void heartbeat_endedSession_is409() {
        PlaySession ended = openSession(42L, NOW.minusSeconds(60));
        ended.end(NOW.minusSeconds(30), "USER_ENDED");
        when(playSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(ended));

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("This session has ended", error.getMessage());
        verifyNoInteractions(catalogClient);
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 18, AC-1. EDGE CASE. Rule (SPEC-R2 7.6; D-21 stale window 180 s): a stale session
     * answers 409 even though it was never ended.
     * Sends: heartbeat for the user's open session last seen 181 seconds ago.
     * Expects: ApiException 409 "This session has ended"; Catalog never called.
     */
    @Test
    void heartbeat_staleSession_is409() {
        PlaySession stale = openSession(42L, NOW.minusSeconds(STALE_SECONDS + 1));
        when(playSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(stale));

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("This session has ended", error.getMessage());
        verifyNoInteractions(catalogClient);
    }

    /**
     * Run 18, AC-1 (idea.md example). Rule (SPEC-R2 7.6, condition 1 again): the subscription
     * became PAST_DUE, so the heartbeat ends the session with NO_SUBSCRIPTION.
     * Sends: heartbeat for the user's session (seen 60 s ago); the current subscription is PAST_DUE.
     * Expects: PlayDeniedException NO_SUBSCRIPTION "Subscribe to play this game."; the session
     * has endedAt NOW and endReason "NO_SUBSCRIPTION" and is saved.
     */
    @Test
    void heartbeat_subscriptionPastDue_endsSession_noSubscription() {
        PlaySession session = givenOwnOpenSession();
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        Subscription pastDue = subscriptionTo(premium());
        pastDue.activate(NOW.plus(Duration.ofDays(30)));
        ReflectionTestUtils.setField(pastDue, "status", SubscriptionStatus.PAST_DUE);
        givenCurrentSubscription(pastDue);

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(ReasonCode.NO_SUBSCRIPTION, denial.getReasonCode());
        assertEquals("Subscribe to play this game.", denial.getMessage());
        assertEndedWith(session, "NO_SUBSCRIPTION");
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6, condition 2 again): the plan no longer covers the game's
     * tier, so the heartbeat ends the session with TIER_TOO_LOW.
     * Sends: heartbeat while the user has Essential (tier 1) and the game is tier 3.
     * Expects: PlayDeniedException TIER_TOO_LOW with the start's message; the session ended NOW
     * with endReason "TIER_TOO_LOW" and saved.
     */
    @Test
    void heartbeat_tierTooLow_endsSession() {
        PlaySession session = givenOwnOpenSession();
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenActiveSubscription(essential());
        when(planRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(3)).thenReturn(Optional.of(ultimate()));

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(ReasonCode.TIER_TOO_LOW, denial.getReasonCode());
        assertEquals("This game is included with Ultimate. Upgrade to play.", denial.getMessage());
        assertEndedWith(session, "TIER_TOO_LOW");
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6, condition 3 again): the game's license has ended, so the
     * heartbeat ends the session with LICENSE_EXPIRED.
     * Sends: heartbeat with an Ultimate plan; the game's licenseEnd was yesterday.
     * Expects: PlayDeniedException LICENSE_EXPIRED "This game has left the GameFlix catalog.";
     * the session ended NOW with endReason "LICENSE_EXPIRED" and saved.
     */
    @Test
    void heartbeat_licenseExpired_endsSession() {
        PlaySession session = givenOwnOpenSession();
        CatalogAccessRules expired = new CatalogAccessRules(GAME_ID, "Test Game", 1,
                NOW.minus(Duration.ofDays(365)), NOW.minus(Duration.ofDays(1)), List.of("US", "EU", "UK"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(expired);
        givenActiveSubscription(ultimate());

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(ReasonCode.LICENSE_EXPIRED, denial.getReasonCode());
        assertEquals("This game has left the GameFlix catalog.", denial.getMessage());
        assertEndedWith(session, "LICENSE_EXPIRED");
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6, condition 4 again): the token's region is not permitted,
     * so the heartbeat ends the session with REGION_BLOCKED.
     * Sends: heartbeat from user 42 with region EU (profile 7); the game permits only US.
     * Expects: PlayDeniedException REGION_BLOCKED "This game isn't available in your region.";
     * the session ended NOW with endReason "REGION_BLOCKED" and saved.
     */
    @Test
    void heartbeat_regionBlocked_endsSession() {
        CurrentUser euUser = new CurrentUser(42L, "USER", "EU", PROFILE_ID);
        PlaySession session = givenOwnOpenSession();
        CatalogAccessRules usOnly = new CatalogAccessRules(GAME_ID, "Test Game", 1,
                NOW.minus(Duration.ofDays(365)), NOW.plus(Duration.ofDays(365)), List.of("US"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(usOnly);
        givenActiveSubscription(ultimate());

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.heartbeat(euUser, SESSION_ID, AUTH_HEADER));

        assertEquals(ReasonCode.REGION_BLOCKED, denial.getReasonCode());
        assertEquals("This game isn't available in your region.", denial.getMessage());
        assertEndedWith(session, "REGION_BLOCKED");
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6; E-6): all four conditions pass → only lastSeenAt moves to
     * now. The session limit is not checked again: an Essential plan (1 session) whose open
     * sessions include this one and another still passes.
     * Sends: heartbeat for the user's session seen 60 s ago; Essential plan, tier-1 game in the US;
     * the open-sessions query (if asked) returns this session and one more active one.
     * Expects: HeartbeatResponse(7, NOW); lastSeenAt NOW; endedAt still null; the session saved.
     */
    @Test
    void heartbeat_allPass_updatesLastSeenOnly() {
        PlaySession session = givenOwnOpenSession();
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenActiveSubscription(essential());
        // lenient: the heartbeat should not ask; if it did, the limit would be reached.
        lenient().when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L))
                .thenReturn(List.of(session, openSession(42L, NOW.minusSeconds(30))));
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        HeartbeatResponse response = entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER);

        assertEquals(SESSION_ID, response.sessionId());
        assertEquals(NOW, response.lastSeenAt());
        assertEquals(NOW, session.getLastSeenAt());
        assertNull(session.getEndedAt());
        assertNull(session.getEndReason());
        verify(playSessionRepository).save(session);
    }

    /**
     * Run 18, AC-1. EDGE CASE. Rule (SPEC-R2 7.6): Catalog unreachable → 503 and the session is
     * left exactly as it was.
     * Sends: heartbeat for the user's session seen 60 s ago while getAccessRules throws 503.
     * Expects: ApiException 503 propagates; lastSeenAt still NOW - 60 s; not ended; not saved.
     */
    @Test
    void heartbeat_catalogDown_is503_andSessionUnchanged() {
        PlaySession session = givenOwnOpenSession();
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenThrow(
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, CatalogClient.CATALOG_UNAVAILABLE_MESSAGE));

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        assertEquals(NOW.minusSeconds(60), session.getLastSeenAt());
        assertNull(session.getEndedAt());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 18 review. Rule (D-98): a game that is no longer published at all (Catalog answers 404
     * to its access rules) has left the catalog, so the heartbeat ends the session like an
     * expired license.
     * Sends: heartbeat for the user's open session while getAccessRules throws ApiException 404.
     * Expects: PlayDeniedException LICENSE_EXPIRED; the session ended at NOW with that reason; saved.
     */
    @Test
    void heartbeat_gameNoLongerPublished_endsAsLicenseExpired() {
        PlaySession session = givenOwnOpenSession();
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenThrow(
                new ApiException(HttpStatus.NOT_FOUND, "Game not found"));

        PlayDeniedException denied = assertThrows(PlayDeniedException.class,
                () -> entitlementService.heartbeat(US_USER, SESSION_ID, AUTH_HEADER));

        assertEquals(ReasonCode.LICENSE_EXPIRED, denied.getReasonCode());
        assertEquals(NOW, session.getEndedAt());
        assertEquals("LICENSE_EXPIRED", session.getEndReason());
        verify(playSessionRepository).save(session);
    }

    // ------------------------------------------- run 18: closeStale, end reasons, end all (AC-3)

    /**
     * Run 18, AC-3 (idea.md "Done when" 4). Rule (SPEC-R2 7.6, REQ-ENT-018): closeStale asks the
     * repository for open sessions last seen before exactly now - 180 s and ends each returned one
     * with STALE. (Which sessions match is the database's job: this test proves the moment asked
     * for and the handling, not the query itself; run 18 review.)
     * Sends: closeStale(NOW); the query for "open and last seen before NOW - 180 s" returns the
     * session idle 181 s (the one idle 179 s does not match it).
     * Expects: the query is asked with exactly NOW - 180 s; the 181 s session has endedAt NOW,
     * endReason "STALE" and is saved; the 179 s session is not ended and not saved.
     */
    @Test
    void closeStale_endsIdle181_leavesIdle179() {
        PlaySession idle181 = openSession(42L, NOW.minusSeconds(181));
        PlaySession idle179 = openSession(43L, NOW.minusSeconds(179));
        when(playSessionRepository.findByEndedAtIsNullAndLastSeenAtBefore(any(Instant.class)))
                .thenReturn(List.of(idle181));

        entitlementService.closeStale(NOW);

        ArgumentCaptor<Instant> moment = ArgumentCaptor.forClass(Instant.class);
        verify(playSessionRepository).findByEndedAtIsNullAndLastSeenAtBefore(moment.capture());
        assertEquals(NOW.minusSeconds(STALE_SECONDS), moment.getValue());
        assertEquals(NOW, idle181.getEndedAt());
        assertEquals("STALE", idle181.getEndReason());
        verify(playSessionRepository).save(idle181);
        assertNull(idle179.getEndedAt());
        verify(playSessionRepository, never()).save(idle179);
    }

    /**
     * Run 18, AC-3. EDGE CASE. Rule (contract: each in its own try/catch): one session failing to
     * save does not stop the next one from closing.
     * Sends: closeStale(NOW) with two stale sessions; saving the first throws.
     * Expects: no exception; the second is ended with STALE and saved.
     */
    @Test
    void closeStale_oneFailure_doesNotStopTheNext() {
        PlaySession first = openSession(42L, NOW.minusSeconds(300));
        PlaySession second = openSession(43L, NOW.minusSeconds(400));
        when(playSessionRepository.findByEndedAtIsNullAndLastSeenAtBefore(NOW.minusSeconds(STALE_SECONDS)))
                .thenReturn(List.of(first, second));
        // One answer for every save (strict stubs): the first session fails, others are returned.
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> {
            if (invocation.getArgument(0) == first) {
                throw new RuntimeException("simulated database failure");
            }
            return invocation.getArgument(0);
        });

        assertDoesNotThrow(() -> entitlementService.closeStale(NOW));

        assertEquals(NOW, second.getEndedAt());
        assertEquals("STALE", second.getEndReason());
        verify(playSessionRepository).save(second);
    }

    /**
     * Run 18, AC-3. Rule (SPEC-R2 7.6 end reasons): ending a session by id sets USER_ENDED.
     * Sends: endSession(user 42, 7) for the user's open session.
     * Expects: endedAt NOW; endReason "USER_ENDED"; saved.
     */
    @Test
    void endSession_setsUserEnded() {
        PlaySession session = givenOwnOpenSession();

        entitlementService.endSession(US_USER, SESSION_ID);

        assertEquals(NOW, session.getEndedAt());
        assertEquals("USER_ENDED", session.getEndReason());
        verify(playSessionRepository).save(session);
    }

    /**
     * Run 18, AC-3. Rule (SPEC-R2 7.6: DELETE /api/v1/sessions ends all of the caller's sessions).
     * Sends: endAllSessions(user 42) with two open sessions (seen 60 s and 10 s ago).
     * Expects: both have endedAt NOW and endReason "USER_ENDED" and are saved.
     */
    @Test
    void endAllSessions_endsEveryOpenSessionWithUserEnded() {
        PlaySession one = openSession(42L, NOW.minusSeconds(60));
        PlaySession two = openSession(42L, NOW.minusSeconds(10));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(two, one));

        entitlementService.endAllSessions(US_USER);

        assertEquals(NOW, one.getEndedAt());
        assertEquals("USER_ENDED", one.getEndReason());
        assertEquals(NOW, two.getEndedAt());
        assertEquals("USER_ENDED", two.getEndReason());
        verify(playSessionRepository).save(one);
        verify(playSessionRepository).save(two);
    }

    /**
     * Run 18, AC-3 (idea.md: a session with a heartbeat every 60 s is still active after 10
     * minutes). Rule E-6: only lastSeenAt decides.
     * Sends: listActiveSessions for a session started 10 minutes ago whose last heartbeat was 60 s
     * ago (seen(NOW - 60 s)).
     * Expects: one active session, with profileId 7, device "Chrome on macOS" and lastSeenAt
     * NOW - 60 s.
     */
    @Test
    void sessionWithHeartbeats_isStillActiveAfterTenMinutes() {
        PlaySession session = openSession(42L, NOW.minusSeconds(600));
        session.seen(NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(session));

        List<ActiveSessionResponse> active = entitlementService.listActiveSessions(US_USER);

        assertEquals(1, active.size());
        assertEquals(PROFILE_ID, active.get(0).profileId());
        assertEquals(DEVICE, active.get(0).device());
        assertEquals(NOW.minusSeconds(60), active.get(0).lastSeenAt());
        assertEquals(NOW.minusSeconds(600), active.get(0).startedAt());
    }

    // ------------------------------------------------------------------ run 18 helpers

    /**
     * @param userId    the owner
     * @param startedAt the start (and so the last-seen moment)
     * @return an open session of game 5 with profile 7 and device "Chrome on macOS", id 7
     */
    private static PlaySession openSession(Long userId, Instant startedAt) {
        PlaySession session = new PlaySession(userId, PROFILE_ID, GAME_ID, "Test Game", DEVICE, startedAt);
        ReflectionTestUtils.setField(session, "id", SESSION_ID);
        return session;
    }

    /** @return user 42's open session 7, seen 60 seconds ago, which findById(7) returns */
    private PlaySession givenOwnOpenSession() {
        PlaySession session = openSession(42L, NOW.minusSeconds(60));
        when(playSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(session));
        return session;
    }

    /** Checks that the heartbeat ended the session NOW with this reason and saved it. */
    private void assertEndedWith(PlaySession session, String reason) {
        assertEquals(NOW, session.getEndedAt());
        assertEquals(reason, session.getEndReason());
        verify(playSessionRepository).save(session);
    }

    // ------------------------------------------- run 19: entitlement overrides (AC-2)

    // The user of idea.md's override example: user 12 in the US, with profile 7.
    private static final Long OVERRIDE_USER_ID = 12L;
    private static final CurrentUser OVERRIDE_USER = new CurrentUser(OVERRIDE_USER_ID, "USER", "US", PROFILE_ID);

    // The overridden game (tier 3) and a game the user has no override for.
    private static final Long OVERRIDE_GAME_ID = 9L;
    private static final Long OTHER_GAME_ID = 4L;

    /**
     * Run 19, AC-2 (idea.md: user 12 has no subscription and an unexpired override for game 9).
     * Rule (SPEC-R2 7.8, REQ-ADM-021): an unexpired override makes conditions 1 and 2 pass.
     * Sends: user 12 (US, no current subscription, no open sessions) starts game 9 (tier 3, open
     * license, US permitted); the override repository answers true for (12, 9, NOW).
     * Expects: a session for game 9 is saved and returned, started NOW.
     */
    @Test
    void override_withoutSubscription_isGranted() {
        givenOverrideGameRules(overrideGameRules(List.of("US", "EU", "UK"), NOW.plus(Duration.ofDays(365))));
        givenNoSubscriptionFor(OVERRIDE_USER_ID);
        givenOverride(OVERRIDE_GAME_ID, true);
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(OVERRIDE_USER_ID)).thenReturn(List.of());
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = entitlementService.startSession(OVERRIDE_USER, OVERRIDE_GAME_ID, DEVICE, AUTH_HEADER);

        assertEquals(OVERRIDE_GAME_ID, session.gameId());
        assertEquals(NOW, session.startedAt());
        verify(playSessionRepository).save(any(PlaySession.class));
    }

    /**
     * Run 19, AC-2 (idea.md: "the session limit used is 1"). Rule (contract): with no subscription
     * granting access, an override allows one session.
     * Sends: user 12 (no subscription, override for game 9) starts game 9 while one session of
     * theirs, seen 60 seconds ago, is still active.
     * Expects: PlayDeniedException SESSION_LIMIT with the singular message; nothing saved.
     */
    @Test
    void override_withoutSubscription_sessionLimitIsOne() {
        givenOverrideGameRules(overrideGameRules(List.of("US", "EU", "UK"), NOW.plus(Duration.ofDays(365))));
        givenNoSubscriptionFor(OVERRIDE_USER_ID);
        givenOverride(OVERRIDE_GAME_ID, true);
        PlaySession active = new PlaySession(OVERRIDE_USER_ID, PROFILE_ID, OVERRIDE_GAME_ID, "Override Game", DEVICE,
                NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(OVERRIDE_USER_ID))
                .thenReturn(List.of(active));

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(OVERRIDE_USER, OVERRIDE_GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.SESSION_LIMIT, denial.getReasonCode());
        assertEquals("Your plan allows 1 person playing at a time. End another session to continue.", denial.getMessage());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 19, AC-2 (idea.md: the same user on game 4 → NO_SUBSCRIPTION). Rule (SPEC-R2 7.8): an
     * override grants one game only.
     * Sends: user 12 (no subscription; override only for game 9) starts game 4 (tier 1, open).
     * Expects: PlayDeniedException NO_SUBSCRIPTION "Subscribe to play this game."; the override
     * repository was asked about game 4 (not 9); nothing saved.
     */
    @Test
    void override_forAnotherGame_isNoSubscription() {
        CatalogAccessRules game4 = new CatalogAccessRules(OTHER_GAME_ID, "Game Four", 1,
                NOW.minus(Duration.ofDays(365)), NOW.plus(Duration.ofDays(365)), List.of("US", "EU", "UK"));
        when(catalogClient.getAccessRules(OTHER_GAME_ID, AUTH_HEADER)).thenReturn(game4);
        givenNoSubscriptionFor(OVERRIDE_USER_ID);
        // No override row matches (12, 4): the mock answers false, as the database would.

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(OVERRIDE_USER, OTHER_GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.NO_SUBSCRIPTION, denial.getReasonCode());
        assertEquals("Subscribe to play this game.", denial.getMessage());
        verify(entitlementOverrideRepository).existsByUserIdAndGameIdAndExpiresAtAfter(OVERRIDE_USER_ID, OTHER_GAME_ID, NOW);
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 19, AC-2 (idea.md: the override expired a second ago → NO_SUBSCRIPTION). EDGE CASE.
     * Rule (contract): an override counts only while expires_at is after now, so the repository
     * must be asked with exactly NOW (a row with expires_at NOW - 1 s does not match it).
     * Sends: user 12 (no subscription) starts game 9; the repository answers false for
     * (12, 9, NOW), as it would for a row that expired at NOW - 1 second.
     * Expects: PlayDeniedException NO_SUBSCRIPTION; the repository was asked with (12, 9, NOW);
     * nothing saved.
     */
    @Test
    void override_expiredASecondAgo_isNoSubscription() {
        givenOverrideGameRules(overrideGameRules(List.of("US", "EU", "UK"), NOW.plus(Duration.ofDays(365))));
        givenNoSubscriptionFor(OVERRIDE_USER_ID);
        givenOverride(OVERRIDE_GAME_ID, false);

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(OVERRIDE_USER, OVERRIDE_GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.NO_SUBSCRIPTION, denial.getReasonCode());
        ArgumentCaptor<Instant> moment = ArgumentCaptor.forClass(Instant.class);
        verify(entitlementOverrideRepository).existsByUserIdAndGameIdAndExpiresAtAfter(
                eq(OVERRIDE_USER_ID), eq(OVERRIDE_GAME_ID), moment.capture());
        assertEquals(NOW, moment.getValue());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 19, AC-2 (idea.md: an override does not beat the region). Rule (SPEC-R2 7.8): condition
     * 4 still applies to an overridden game.
     * Sends: user 12 (US, no subscription, override for game 9) starts game 9, which permits EU only.
     * Expects: PlayDeniedException REGION_BLOCKED "This game isn't available in your region.".
     */
    @Test
    void override_regionNotPermitted_isRegionBlocked() {
        givenOverrideGameRules(overrideGameRules(List.of("EU"), NOW.plus(Duration.ofDays(365))));
        lenientNoSubscriptionFor(OVERRIDE_USER_ID);
        lenient().when(entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(OVERRIDE_USER_ID, OVERRIDE_GAME_ID, NOW))
                .thenReturn(true);

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(OVERRIDE_USER, OVERRIDE_GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.REGION_BLOCKED, denial.getReasonCode());
        assertEquals("This game isn't available in your region.", denial.getMessage());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 19, AC-2 (spec: license outside the window → LICENSE_EXPIRED). Rule (SPEC-R2 7.8):
     * condition 3 still applies to an overridden game.
     * Sends: user 12 (US, no subscription, override for game 9) starts game 9, whose license ended
     * yesterday.
     * Expects: PlayDeniedException LICENSE_EXPIRED "This game has left the GameFlix catalog.".
     */
    @Test
    void override_licenseEnded_isLicenseExpired() {
        givenOverrideGameRules(overrideGameRules(List.of("US", "EU", "UK"), NOW.minus(Duration.ofDays(1))));
        lenientNoSubscriptionFor(OVERRIDE_USER_ID);
        lenient().when(entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(OVERRIDE_USER_ID, OVERRIDE_GAME_ID, NOW))
                .thenReturn(true);

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(OVERRIDE_USER, OVERRIDE_GAME_ID, DEVICE, AUTH_HEADER));

        assertEquals(ReasonCode.LICENSE_EXPIRED, denial.getReasonCode());
        assertEquals("This game has left the GameFlix catalog.", denial.getMessage());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
    }

    /**
     * Run 19, AC-2 (idea.md: the heartbeat honours the override the same way). Rule (SPEC-R2 7.6,
     * 7.8): the heartbeat's conditions 1 and 2 pass through the override.
     * Sends: heartbeat by user 12 (no subscription, override for game 9) for their open session 7
     * of game 9, seen 60 seconds ago.
     * Expects: HeartbeatResponse(7, NOW); lastSeenAt NOW; the session not ended and saved.
     */
    @Test
    void override_heartbeat_isAccepted() {
        PlaySession session = new PlaySession(OVERRIDE_USER_ID, PROFILE_ID, OVERRIDE_GAME_ID, "Override Game", DEVICE,
                NOW.minusSeconds(60));
        ReflectionTestUtils.setField(session, "id", SESSION_ID);
        when(playSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(session));
        givenOverrideGameRules(overrideGameRules(List.of("US", "EU", "UK"), NOW.plus(Duration.ofDays(365))));
        givenNoSubscriptionFor(OVERRIDE_USER_ID);
        givenOverride(OVERRIDE_GAME_ID, true);
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        HeartbeatResponse response = entitlementService.heartbeat(OVERRIDE_USER, SESSION_ID, AUTH_HEADER);

        assertEquals(SESSION_ID, response.sessionId());
        assertEquals(NOW, response.lastSeenAt());
        assertEquals(NOW, session.getLastSeenAt());
        assertNull(session.getEndedAt());
        verify(playSessionRepository).save(session);
    }

    /**
     * Run 19, AC-2. Rule (contract: "the plan's limit when the user's current subscription grants
     * access, otherwise 1"): a Premium subscriber with an override for a tier-3 game keeps the
     * plan's 2 sessions.
     * Sends: user 12 with an ACTIVE Premium (tier 2, 2 sessions) subscription and an override for
     * game 9 (tier 3) starts game 9 while one session of theirs is active.
     * Expects: the start is granted (a second session is saved and returned).
     */
    @Test
    void override_withPremiumSubscription_usesThePlansSessionLimit() {
        givenOverrideGameRules(overrideGameRules(List.of("US", "EU", "UK"), NOW.plus(Duration.ofDays(365))));
        Subscription premium = new Subscription(OVERRIDE_USER_ID, premium(), BillingInterval.MONTHLY, "USD",
                NOW.minus(Duration.ofDays(1)), "2026-12", NOW.minus(Duration.ofDays(1)));
        premium.activate(NOW.plus(Duration.ofDays(30)));
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(OVERRIDE_USER_ID), anyCollection()))
                .thenReturn(Optional.of(premium));
        givenOverride(OVERRIDE_GAME_ID, true);
        PlaySession active = new PlaySession(OVERRIDE_USER_ID, PROFILE_ID, GAME_ID, "Test Game", DEVICE, NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(OVERRIDE_USER_ID))
                .thenReturn(List.of(active));
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = entitlementService.startSession(OVERRIDE_USER, OVERRIDE_GAME_ID, DEVICE, AUTH_HEADER);

        assertEquals(OVERRIDE_GAME_ID, session.gameId());
        verify(playSessionRepository).save(any(PlaySession.class));
    }

    // ------------------------------------------------------------------ run 19 helpers

    /**
     * @param regions    the regions game 9 may be played in
     * @param licenseEnd the end of game 9's license (it started a year ago)
     * @return the rules of game 9, "Override Game", tier 3
     */
    private static CatalogAccessRules overrideGameRules(List<String> regions, Instant licenseEnd) {
        return new CatalogAccessRules(OVERRIDE_GAME_ID, "Override Game", 3,
                NOW.minus(Duration.ofDays(365)), licenseEnd, regions);
    }

    /** Makes Catalog answer these rules for game 9. */
    private void givenOverrideGameRules(CatalogAccessRules rules) {
        when(catalogClient.getAccessRules(OVERRIDE_GAME_ID, AUTH_HEADER)).thenReturn(rules);
    }

    /** Makes the repository find no current subscription for this user. */
    private void givenNoSubscriptionFor(Long userId) {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(userId), anyCollection()))
                .thenReturn(Optional.empty());
    }

    /**
     * The same as {@link #givenNoSubscriptionFor} but lenient (Mockito does not complain if it is
     * unused). The service reads the subscription first today; the leniency only keeps these tests
     * independent of that order (run 19 review: comment corrected).
     */
    private void lenientNoSubscriptionFor(Long userId) {
        lenient().when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(userId), anyCollection()))
                .thenReturn(Optional.empty());
    }

    /**
     * Makes the override repository answer for (user 12, this game, exactly NOW). Strict stubbing
     * means a question with any other moment fails the test.
     */
    private void givenOverride(Long gameId, boolean exists) {
        when(entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(OVERRIDE_USER_ID, gameId, NOW))
                .thenReturn(exists);
    }
}
