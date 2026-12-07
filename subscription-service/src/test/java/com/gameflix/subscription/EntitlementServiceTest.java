package com.gameflix.subscription;

import com.gameflix.subscription.dto.CatalogAccessRules;
import com.gameflix.subscription.dto.StartedSessionResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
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

    // A signed-in user in the US, as SecurityConfig would build it from a token.
    private static final CurrentUser US_USER = new CurrentUser(42L, "USER", "US");

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private CatalogClient catalogClient;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private PlaySessionRepository playSessionRepository;

    private EntitlementService entitlementService;

    /** Builds the real service with the mocks and a clock that always says {@link #NOW}. */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        entitlementService = new EntitlementService(catalogClient, subscriptionRepository, planRepository,
                playSessionRepository, fixedClock, STALE_SECONDS);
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
                () -> entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER));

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
                () -> entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER));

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
                () -> entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER));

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
        CurrentUser euUser = new CurrentUser(42L, "USER", "EU");
        CatalogAccessRules usOnly = new CatalogAccessRules(GAME_ID, "US Game", 1,
                NOW.minus(Duration.ofDays(365)), NOW.plus(Duration.ofDays(365)), List.of("US"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(usOnly);
        givenActiveSubscription(ultimate());

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(euUser, GAME_ID, AUTH_HEADER));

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
        PlaySession recent = new PlaySession(42L, 9L, "Other Game", NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(recent));

        PlayDeniedException denial = assertThrows(PlayDeniedException.class,
                () -> entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER));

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

        StartedSessionResponse session = entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER);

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
                () -> entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER));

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
        PlaySession stale = new PlaySession(42L, 9L, "Other Game", NOW.minusSeconds(STALE_SECONDS + 1));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(stale));
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StartedSessionResponse session = entitlementService.startSession(US_USER, GAME_ID, AUTH_HEADER);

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

        StartedSessionResponse session = onDec20.startSession(US_USER, GAME_ID, AUTH_HEADER);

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
                () -> onJan1.startSession(US_USER, GAME_ID, AUTH_HEADER));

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
                playSessionRepository, Clock.fixed(now, ZoneOffset.UTC), STALE_SECONDS);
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
}
