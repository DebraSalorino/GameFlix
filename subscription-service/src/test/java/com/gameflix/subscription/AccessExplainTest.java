package com.gameflix.subscription;

import com.gameflix.subscription.dto.AccessCheckResponse;
import com.gameflix.subscription.dto.AccessCondition;
import com.gameflix.subscription.dto.CatalogAccessRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the access explanation, {@link EntitlementService#explain} (run 34-access-explain,
 * spec.md AC-2, AC-3 and AC-4; docs/SPEC.md section 7 order and reason codes; SPEC-R2 sections 7.1
 * and 7.8; rule E-3).
 *
 * <p>Where it sits: the same set-up as {@link EntitlementServiceTest}. {@link CatalogClient} and the
 * repositories are Mockito mocks and the clock is fixed at {@link #NOW}, so no MySQL, no Catalog
 * and no network are needed. The service is built with the run 34 constructor: the seven
 * parameters of run 19 plus {@link RegionCurrencyRepository}, last, which gives the region names.
 *
 * <p>Region names are stubbed on {@code regionCurrencyRepository.findById(code)}, the lookup that
 * {@code JpaRepository} already offers for the region code key.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
// @MockitoSettings(strictness = LENIENT): a stub the service does not need is not an error. explain
// reads all five conditions, and these tests should not depend on the exact lookups it makes
// (for example existsBy... and findFirstBy... for the same override).
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AccessExplainTest {

    // The fixed "now" of every test: December 8, 2026, noon UTC.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The stale window, as in application.properties (180 seconds, D-21).
    private static final long STALE_SECONDS = 180;

    // The Authorization header the controller would forward; its value does not matter to mocks.
    private static final String AUTH_HEADER = "Bearer test-token";

    // The game the tests ask about.
    private static final Long GAME_ID = 5L;

    // The profile and device a play start needs (SPEC-R2 7.6); explain needs neither.
    private static final Long PROFILE_ID = 7L;
    private static final String DEVICE = "Chrome on macOS";

    // A signed-in user in the US with a profile, as SecurityConfig would build it from a token.
    private static final CurrentUser US_USER = new CurrentUser(42L, "USER", "US", PROFILE_ID);

    // The period end of the ACTIVE subscriptions below: "Active until December 31, 2026".
    private static final Instant PERIOD_END = Instant.parse("2026-12-31T12:00:00Z");

    // The license end of the open games below: "In the catalog until December 21, 2026".
    private static final Instant LICENSE_END = Instant.parse("2026-12-21T12:00:00Z");

    // The five condition keys, in the fixed order of docs/SPEC.md section 7.
    private static final List<String> KEYS_IN_ORDER = List.of("SUBSCRIPTION", "PLAN", "AVAILABILITY", "REGION", "SESSIONS");

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private CatalogClient catalogClient;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private PlaySessionRepository playSessionRepository;

    @Mock
    private EntitlementOverrideRepository entitlementOverrideRepository;

    // Run 34: the eighth constructor parameter, for the region display names.
    @Mock
    private RegionCurrencyRepository regionCurrencyRepository;

    private EntitlementService entitlementService;

    /**
     * Builds the real service with the mocks and a clock that always says {@link #NOW}, and gives
     * the three seeded regions their display names (spec.md "Region names").
     */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        entitlementService = new EntitlementService(catalogClient, subscriptionRepository, planRepository,
                playSessionRepository, fixedClock, STALE_SECONDS, entitlementOverrideRepository,
                regionCurrencyRepository);

        when(regionCurrencyRepository.findById("US"))
                .thenReturn(Optional.of(new RegionCurrency("US", "USD", "the United States")));
        when(regionCurrencyRepository.findById("EU"))
                .thenReturn(Optional.of(new RegionCurrency("EU", "EUR", "the European Union")));
        when(regionCurrencyRepository.findById("UK"))
                .thenReturn(Optional.of(new RegionCurrency("UK", "GBP", "the United Kingdom")));

        // By default the user has no open sessions and no override; tests that need them say so.
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(anyLong())).thenReturn(List.of());
        when(entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(anyLong(), anyLong(), any(Instant.class)))
                .thenReturn(false);
        when(entitlementOverrideRepository.findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc(
                anyLong(), anyLong(), any(Instant.class))).thenReturn(Optional.empty());

        // The plan that includes each tier, as seeded (used for "does not include {plan} games").
        when(planRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(1)).thenReturn(Optional.of(essential()));
        when(planRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(2)).thenReturn(Optional.of(premium()));
        when(planRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(3)).thenReturn(Optional.of(ultimate()));
    }

    // ------------------------------------------------------------------ AC-2: the examples

    /**
     * Run 34, AC-2 (idea.md Behavior, the JSON example). Rule (spec.md "Details", "Order"): when all
     * five conditions pass, allowed is true, reasonCode is null, and the five conditions come in
     * order with their details.
     * Sends: explain for a US user with an ACTIVE Premium subscription (2 sessions, period end
     * December 31, 2026) and one active session, on a tier-2 game licensed until December 21, 2026.
     * Expects: gameId 5, allowed true, reasonCode null; SUBSCRIPTION "Active until December 31,
     * 2026", PLAN "Premium covers this game", AVAILABILITY "In the catalog until December 21, 2026",
     * REGION "Available in the United States", SESSIONS "1 of 2 in use", all passed.
     */
    @Test
    void allPass_premiumOnTierTwo_reportsFiveConditions() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        givenActiveSessions(1);

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertEquals(GAME_ID, response.gameId());
        assertTrue(response.allowed());
        assertNull(response.reasonCode());
        assertKeysInOrder(response);
        assertCondition(response, 0, "SUBSCRIPTION", true, "Active until December 31, 2026");
        assertCondition(response, 1, "PLAN", true, "Premium covers this game");
        assertCondition(response, 2, "AVAILABILITY", true, "In the catalog until December 21, 2026");
        assertCondition(response, 3, "REGION", true, "Available in the United States");
        assertCondition(response, 4, "SESSIONS", true, "1 of 2 in use");
    }

    /**
     * Run 34, AC-2 (idea.md: an Essential subscriber on a Premium game). Rule (spec.md "Details"):
     * a plan below the game's tier fails PLAN with the plan names from the plan table, the reason is
     * TIER_TOO_LOW, and the other four conditions are still reported.
     * Sends: explain for a US user with an ACTIVE Essential subscription (1 session, no open
     * sessions) on a tier-2 game; the plan table says tier 2 is Premium.
     * Expects: allowed false, reasonCode "TIER_TOO_LOW"; PLAN false "Essential does not include
     * Premium games"; SUBSCRIPTION, AVAILABILITY, REGION true; SESSIONS true "0 of 1 in use".
     */
    @Test
    void essentialOnPremiumGame_planFails_tierTooLow_othersReported() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(essential());

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertFalse(response.allowed());
        assertEquals("TIER_TOO_LOW", response.reasonCode());
        assertKeysInOrder(response);
        assertCondition(response, 0, "SUBSCRIPTION", true, "Active until December 31, 2026");
        assertCondition(response, 1, "PLAN", false, "Essential does not include Premium games");
        assertCondition(response, 2, "AVAILABILITY", true, "In the catalog until December 21, 2026");
        assertCondition(response, 3, "REGION", true, "Available in the United States");
        assertCondition(response, 4, "SESSIONS", true, "0 of 1 in use");
    }

    /**
     * Run 34, AC-2 (idea.md: no subscription). Rule (spec.md "Details"): without a plan that grants
     * access and without an override, SUBSCRIPTION and PLAN fail and the session limit shown is 0,
     * which does not pass.
     * Sends: explain for a US user with no current subscription and no override, on an open
     * tier-1 game.
     * Expects: allowed false, reasonCode "NO_SUBSCRIPTION"; SUBSCRIPTION false "No active
     * subscription"; PLAN false "No plan"; AVAILABILITY and REGION true; SESSIONS false "0 of 0 in use".
     */
    @Test
    void noSubscription_subscriptionPlanAndSessionsFail() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenNoSubscription();

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertFalse(response.allowed());
        assertEquals("NO_SUBSCRIPTION", response.reasonCode());
        assertKeysInOrder(response);
        assertCondition(response, 0, "SUBSCRIPTION", false, "No active subscription");
        assertCondition(response, 1, "PLAN", false, "No plan");
        assertCondition(response, 2, "AVAILABILITY", true, "In the catalog until December 21, 2026");
        assertCondition(response, 3, "REGION", true, "Available in the United States");
        assertCondition(response, 4, "SESSIONS", false, "0 of 0 in use");
    }

    /**
     * Run 34, AC-2 (idea.md: a user with an unexpired override). Rule (SPEC-R2 7.8; spec.md
     * "Details", "Override expiry"): an override makes SUBSCRIPTION and PLAN pass with the
     * override's expiry date, read with findFirstBy...OrderByExpiresAtDesc(user, game, NOW); with no
     * plan the session limit is 1.
     * Sends: explain for a US user with no subscription and an override for game 5 (tier 3) that
     * expires December 15, 2026, no open sessions.
     * Expects: allowed true, reasonCode null; SUBSCRIPTION and PLAN true "Granted by support until
     * December 15, 2026"; SESSIONS true "0 of 1 in use".
     */
    @Test
    void overrideWithoutPlan_subscriptionAndPlanGrantedBySupport() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenNoSubscription();
        Instant expiresAt = Instant.parse("2026-12-15T12:00:00Z");
        EntitlementOverride override = new EntitlementOverride(42L, GAME_ID, "Support case", expiresAt, 1L,
                NOW.minus(Duration.ofDays(1)));
        when(entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(42L, GAME_ID, NOW)).thenReturn(true);
        when(entitlementOverrideRepository.findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc(42L, GAME_ID, NOW))
                .thenReturn(Optional.of(override));

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertTrue(response.allowed());
        assertNull(response.reasonCode());
        assertKeysInOrder(response);
        assertCondition(response, 0, "SUBSCRIPTION", true, "Granted by support until December 15, 2026");
        assertCondition(response, 1, "PLAN", true, "Granted by support until December 15, 2026");
        assertCondition(response, 2, "AVAILABILITY", true, "In the catalog until December 21, 2026");
        assertCondition(response, 3, "REGION", true, "Available in the United States");
        assertCondition(response, 4, "SESSIONS", true, "0 of 1 in use");
    }

    /**
     * Run 34, AC-2 (idea.md: a subscription in GRACE). Rule (SPEC-R2 7.1, 7.4; spec.md "Details"):
     * GRACE still grants access for 7 days after the failed payment, and the detail names the day
     * that access ends.
     * Sends: explain for a US user whose Premium subscription entered GRACE on December 5, 2026 at
     * noon UTC (3 days before NOW), on a tier-2 game.
     * Expects: allowed true; SUBSCRIPTION true "Payment failed; access until December 12, 2026";
     * PLAN true "Premium covers this game".
     */
    @Test
    void grace_subscriptionPasses_paymentFailedUntilGraceEnd() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        Instant graceStart = Instant.parse("2026-12-05T12:00:00Z");
        Subscription grace = subscriptionTo(premium());
        grace.activate(graceStart);
        grace.startGrace(graceStart);
        givenCurrentSubscription(grace);

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertTrue(response.allowed());
        assertNull(response.reasonCode());
        assertCondition(response, 0, "SUBSCRIPTION", true, "Payment failed; access until December 12, 2026");
        assertCondition(response, 1, "PLAN", true, "Premium covers this game");
    }

    /**
     * Run 34, AC-2 (spec.md "Details": CANCELED with access). Rule (SPEC-R2 7.3): a canceled
     * subscription keeps access until its period end, and the detail says so.
     * Sends: explain for a US user whose Premium subscription (period end December 31, 2026) was
     * canceled this morning, on a tier-2 game.
     * Expects: allowed true; SUBSCRIPTION true "Canceled; access until December 31, 2026".
     */
    @Test
    void canceledBeforePeriodEnd_subscriptionPasses_canceledUntilPeriodEnd() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        Subscription canceled = subscriptionTo(premium());
        canceled.activate(PERIOD_END);
        canceled.cancel(Instant.parse("2026-12-08T09:00:00Z"));
        givenCurrentSubscription(canceled);

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertTrue(response.allowed());
        assertCondition(response, 0, "SUBSCRIPTION", true, "Canceled; access until December 31, 2026");
    }

    /**
     * Run 34 (spec.md "Details": AVAILABILITY not yet started). Rule (docs/SPEC.md section 7,
     * condition 3): a game whose license starts tomorrow is not in the catalog yet.
     * Sends: explain for a US Premium user on a tier-1 game licensed from NOW + 1 day.
     * Expects: allowed false, reasonCode "LICENSE_EXPIRED"; AVAILABILITY false "Not in the catalog yet".
     */
    @Test
    void licenseNotStarted_availabilityFails_notInTheCatalogYet() {
        CatalogAccessRules notYet = new CatalogAccessRules(GAME_ID, "Future Game", 1,
                NOW.plus(Duration.ofDays(1)), LICENSE_END, List.of("US", "EU", "UK"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(notYet);
        givenActiveSubscription(premium());

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertFalse(response.allowed());
        assertEquals("LICENSE_EXPIRED", response.reasonCode());
        assertCondition(response, 2, "AVAILABILITY", false, "Not in the catalog yet");
    }

    /**
     * Run 34 (spec.md "Region names": a missing name shows the code; "Details": no region on the
     * token). Rule (docs/SPEC.md section 7, condition 4).
     * Sends: explain for a Premium user in "US" while the US row has no display name; then for a
     * user whose token has no region.
     * Expects: REGION true "Available in US"; then REGION false "No region on your account" and
     * reasonCode "REGION_BLOCKED".
     */
    @Test
    void regionWithoutName_showsCode_andNoRegion_isReported() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenActiveSubscription(premium());
        when(regionCurrencyRepository.findById("US")).thenReturn(Optional.of(new RegionCurrency("US", "USD", null)));

        AccessCheckResponse unnamed = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);
        CurrentUser noRegion = new CurrentUser(42L, "USER", null, PROFILE_ID);
        AccessCheckResponse missing = entitlementService.explain(noRegion, GAME_ID, AUTH_HEADER);

        assertCondition(unnamed, 3, "REGION", true, "Available in US");
        assertFalse(missing.allowed());
        assertEquals("REGION_BLOCKED", missing.reasonCode());
        assertCondition(missing, 3, "REGION", false, "No region on your account");
    }

    /**
     * Run 34 (spec.md contract: "profileId not required"). Rule: explain starts nothing, so unlike
     * a play start it does not ask for a selected profile.
     * Sends: explain for a US Premium user whose token has no profileId, on a tier-2 game.
     * Expects: no exception; allowed true.
     */
    @Test
    void withoutProfile_explainStillAnswers() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        CurrentUser noProfile = new CurrentUser(42L, "USER", "US");

        AccessCheckResponse response = entitlementService.explain(noProfile, GAME_ID, AUTH_HEADER);

        assertTrue(response.allowed());
    }

    /**
     * Run 34 (spec.md "Errors"). Rule: Catalog's 404 (an unknown or DRAFT game) passes through as
     * the same ApiException, so the controller answers 404 {"message":"Game not found"}.
     * Sends: explain while CatalogClient throws ApiException(404, "Game not found").
     * Expects: that exception, status 404; no subscription lookup.
     */
    @Test
    void catalogNotFound_passesThe404Through() {
        ApiException notFound = new ApiException(HttpStatus.NOT_FOUND, "Game not found");
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenThrow(notFound);

        ApiException error = assertThrows(ApiException.class,
                () -> entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER));

        assertSame(notFound, error);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        verify(subscriptionRepository, never()).findFirstByUserIdAndStatusInOrderByIdDesc(anyLong(), anyCollection());
    }

    // ------------------------------------------- AC-3: explain agrees with the play decision

    /**
     * Run 34, AC-3 (single failure 1, no subscription). Rule (E-3): explain answers what a play
     * request would answer now.
     * Sends: a US user with no subscription and no override asks to play, then to explain, an open
     * tier-1 game.
     * Expects: startSession is denied NO_SUBSCRIPTION; explain gives allowed false and the same
     * reason; the failed conditions are SUBSCRIPTION, PLAN and SESSIONS.
     */
    @Test
    void agrees_noSubscription() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenNoSubscription();

        String playReason = playReason(US_USER);
        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertEquals("NO_SUBSCRIPTION", playReason);
        assertFalse(response.allowed());
        assertEquals(playReason, response.reasonCode());
        assertEquals(List.of("SUBSCRIPTION", "PLAN", "SESSIONS"), failedKeys(response));
    }

    /**
     * Run 34, AC-3 (single failure 2, tier). Rule (E-3).
     * Sends: a US Essential user asks to play, then to explain, an open tier-3 game.
     * Expects: startSession is denied TIER_TOO_LOW; explain gives allowed false and the same
     * reason; only PLAN failed, with "Essential does not include Ultimate games".
     */
    @Test
    void agrees_tierTooLow() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenActiveSubscription(essential());

        String playReason = playReason(US_USER);
        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertEquals("TIER_TOO_LOW", playReason);
        assertFalse(response.allowed());
        assertEquals(playReason, response.reasonCode());
        assertEquals(List.of("PLAN"), failedKeys(response));
        assertCondition(response, 1, "PLAN", false, "Essential does not include Ultimate games");
    }

    /**
     * Run 34, AC-3 (single failure 3, licence). Rule (E-3).
     * Sends: a US Ultimate user asks to play, then to explain, a tier-1 game whose license ended
     * yesterday.
     * Expects: startSession is denied LICENSE_EXPIRED; explain gives allowed false and the same
     * reason; only AVAILABILITY failed, with "Not in the catalog".
     */
    @Test
    void agrees_licenseExpired() {
        CatalogAccessRules expired = new CatalogAccessRules(GAME_ID, "Old Game", 1,
                NOW.minus(Duration.ofDays(365)), NOW.minus(Duration.ofDays(1)), List.of("US", "EU", "UK"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(expired);
        givenActiveSubscription(ultimate());

        String playReason = playReason(US_USER);
        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertEquals("LICENSE_EXPIRED", playReason);
        assertFalse(response.allowed());
        assertEquals(playReason, response.reasonCode());
        assertEquals(List.of("AVAILABILITY"), failedKeys(response));
        assertCondition(response, 2, "AVAILABILITY", false, "Not in the catalog");
    }

    /**
     * Run 34, AC-3 (single failure 4, region). Rule (E-3).
     * Sends: an EU Ultimate user asks to play, then to explain, an open tier-1 game permitted in
     * the US only.
     * Expects: startSession is denied REGION_BLOCKED; explain gives allowed false and the same
     * reason; only REGION failed, with "Not available in the European Union".
     */
    @Test
    void agrees_regionBlocked() {
        CurrentUser euUser = new CurrentUser(42L, "USER", "EU", PROFILE_ID);
        CatalogAccessRules usOnly = new CatalogAccessRules(GAME_ID, "US Game", 1,
                NOW.minus(Duration.ofDays(365)), LICENSE_END, List.of("US"));
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(usOnly);
        givenActiveSubscription(ultimate());

        String playReason = playReason(euUser);
        AccessCheckResponse response = entitlementService.explain(euUser, GAME_ID, AUTH_HEADER);

        assertEquals("REGION_BLOCKED", playReason);
        assertFalse(response.allowed());
        assertEquals(playReason, response.reasonCode());
        assertEquals(List.of("REGION"), failedKeys(response));
        assertCondition(response, 3, "REGION", false, "Not available in the European Union");
    }

    /**
     * Run 34, AC-3 (single failure 5, sessions). Rule (E-3).
     * Sends: a US Essential user (1 session) with one active session asks to play, then to
     * explain, an open tier-1 game.
     * Expects: startSession is denied SESSION_LIMIT; explain gives allowed false and the same
     * reason; only SESSIONS failed, with "1 of 1 in use".
     */
    @Test
    void agrees_sessionLimit() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenActiveSubscription(essential());
        givenActiveSessions(1);

        String playReason = playReason(US_USER);
        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertEquals("SESSION_LIMIT", playReason);
        assertFalse(response.allowed());
        assertEquals(playReason, response.reasonCode());
        assertEquals(List.of("SESSIONS"), failedKeys(response));
        assertCondition(response, 4, "SESSIONS", false, "1 of 1 in use");
    }

    /**
     * Run 34, AC-3 (no failure). Rule (E-3): when a play start would be granted, explain allows.
     * Sends: a US Premium user with no open sessions asks to play, then to explain, an open tier-2
     * game; the session repository hands back what it is asked to save.
     * Expects: startSession succeeds (no reason); explain gives allowed true, reasonCode null and
     * no failed condition.
     */
    @Test
    void agrees_allPass() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String playReason = playReason(US_USER);
        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertNull(playReason);
        assertTrue(response.allowed());
        assertNull(response.reasonCode());
        assertEquals(List.of(), failedKeys(response));
    }

    // ------------------------------------------------------------------ AC-4: no side effects

    /**
     * Run 34, AC-4. Rule (spec.md "Side effects"): explain saves no PlaySession, changes no
     * session and never records play history, even when access would be granted.
     * Sends: explain for a US Premium user with one active session, on an open tier-2 game.
     * Expects: allowed true; playSessionRepository.save and catalogClient.recordPlay never
     * called; the open session's last-seen time unchanged.
     */
    @Test
    void explain_grantedCase_savesNothing_andRecordsNoPlay() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(2));
        givenActiveSubscription(premium());
        PlaySession open = new PlaySession(42L, PROFILE_ID, 9L, "Other Game", DEVICE, NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(open));

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertTrue(response.allowed());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
        verify(catalogClient, never()).recordPlay(anyLong(), anyString());
        assertEquals(NOW.minusSeconds(60), open.getLastSeenAt());
        assertNull(open.getEndedAt());
    }

    /**
     * Run 34, AC-4. Rule (spec.md "Side effects"): a denied explain also writes nothing (it does
     * not end sessions the way a failed heartbeat does).
     * Sends: explain for a US Essential user with one active session, on a tier-3 game.
     * Expects: allowed false; save and recordPlay never called; the open session not ended.
     */
    @Test
    void explain_deniedCase_savesNothing_andRecordsNoPlay() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenActiveSubscription(essential());
        PlaySession open = new PlaySession(42L, PROFILE_ID, 9L, "Other Game", DEVICE, NOW.minusSeconds(60));
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(List.of(open));

        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);

        assertFalse(response.allowed());
        verify(playSessionRepository, never()).save(any(PlaySession.class));
        verify(catalogClient, never()).recordPlay(anyLong(), anyString());
        assertNull(open.getEndedAt());
    }

    // ------------------------------------------------------------------ helpers

    // ------------------------------------------------------------------ agreement in risky cases (run 34 review)

    /**
     * Run 34 review, finding 1. Rule (E-3; SPEC-R2 7.8): an override lets a too-low plan play.
     * Sends: a US Essential user with an unexpired override for this tier-3 game.
     * Expects: play and explain both allow (no reason code).
     */
    @Test
    void agrees_overrideWithTooLowPlan() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenActiveSubscription(essential());
        givenOverride();
        // Play is granted here, so startSession saves a session: the stand-in returns it.
        when(playSessionRepository.save(any(PlaySession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertAgrees(null);
    }

    /**
     * Run 34 review, finding 1. Rule (SPEC-R2 7.8): without a plan an override allows 1 session.
     * Sends: a US user with no subscription, an override, and one active session.
     * Expects: play and explain both answer SESSION_LIMIT; SESSIONS "1 of 1 in use".
     */
    @Test
    void agrees_overrideWithoutPlan_sessionLimitOfOne() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(3));
        givenNoSubscription();
        givenOverride();
        givenActiveSessions(1);

        AccessCheckResponse response = assertAgrees("SESSION_LIMIT");
        assertCondition(response, 4, "SESSIONS", false, "1 of 1 in use");
    }

    /**
     * Run 34 review, finding 1. Rule (SPEC-R2 7.1): GRACE gives access only for 7 days.
     * Sends: a US Premium user in GRACE since 8 days before NOW, on a tier-1 game.
     * Expects: both NO_SUBSCRIPTION; SUBSCRIPTION "Payment failed; access ended".
     */
    @Test
    void agrees_graceExpired() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        Subscription subscription = subscriptionTo(premium());
        subscription.activate(NOW.minus(Duration.ofDays(8)));
        subscription.startGrace(NOW.minus(Duration.ofDays(8)));
        givenCurrentSubscription(subscription);

        AccessCheckResponse response = assertAgrees("NO_SUBSCRIPTION");
        assertCondition(response, 0, "SUBSCRIPTION", false, "Payment failed; access ended");
    }

    /**
     * Run 34 review, finding 1. Rule (SPEC-R2 7.1): PAST_DUE gives no access.
     * Sends: a US Premium user whose subscription is PAST_DUE.
     * Expects: both NO_SUBSCRIPTION; SUBSCRIPTION "Payment failed; access ended".
     */
    @Test
    void agrees_pastDue() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        Subscription subscription = subscriptionTo(premium());
        subscription.activate(NOW.minus(Duration.ofDays(10)));
        subscription.startGrace(NOW.minus(Duration.ofDays(10)));
        subscription.markPastDue();
        givenCurrentSubscription(subscription);

        AccessCheckResponse response = assertAgrees("NO_SUBSCRIPTION");
        assertCondition(response, 0, "SUBSCRIPTION", false, "Payment failed; access ended");
    }

    /**
     * Run 34 review, finding 1. Rule (SPEC-R2 7.1): CANCELED gives access only until periodEnd.
     * Sends: a US Premium user, canceled, whose period ended a day before NOW.
     * Expects: both NO_SUBSCRIPTION; SUBSCRIPTION "Ended on December 7, 2026".
     */
    @Test
    void agrees_canceledAfterPeriodEnd() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        Subscription subscription = subscriptionTo(premium());
        subscription.activate(NOW.minus(Duration.ofDays(1)));
        subscription.cancel(NOW.minus(Duration.ofDays(20)));
        givenCurrentSubscription(subscription);

        AccessCheckResponse response = assertAgrees("NO_SUBSCRIPTION");
        assertCondition(response, 0, "SUBSCRIPTION", false, "Ended on December 7, 2026");
    }

    /**
     * Run 34 review, finding 1. Rule (M-05: missing information is never a grant).
     * Sends: a US Premium user whose ACTIVE subscription has no periodEnd.
     * Expects: both NO_SUBSCRIPTION; SUBSCRIPTION "No active subscription".
     */
    @Test
    void agrees_activeWithoutPeriodEnd() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        Subscription subscription = subscriptionTo(premium());
        subscription.activate(null);
        givenCurrentSubscription(subscription);

        AccessCheckResponse response = assertAgrees("NO_SUBSCRIPTION");
        assertCondition(response, 0, "SUBSCRIPTION", false, "No active subscription");
    }

    /**
     * Run 34 review, finding 1. Rule (M-05): a game without licence dates is never playable.
     * Sends: a US Premium user; the rules have no licence dates.
     * Expects: both LICENSE_EXPIRED; AVAILABILITY "Not in the catalog".
     */
    @Test
    void agrees_missingLicenceDates() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER))
                .thenReturn(new CatalogAccessRules(GAME_ID, "Test Game", 1, null, null, List.of("US")));
        givenActiveSubscription(premium());

        AccessCheckResponse response = assertAgrees("LICENSE_EXPIRED");
        assertCondition(response, 2, "AVAILABILITY", false, "Not in the catalog");
    }

    /**
     * Run 34 review, finding 1. Rule (M-05): a token without a region is never a grant.
     * Sends: a Premium user whose token has no region.
     * Expects: both REGION_BLOCKED; REGION "No region on your account".
     */
    @Test
    void agrees_missingRegion() {
        when(catalogClient.getAccessRules(GAME_ID, AUTH_HEADER)).thenReturn(openRules(1));
        givenActiveSubscription(premium());
        CurrentUser noRegion = new CurrentUser(42L, "USER", null, PROFILE_ID);

        String playReason = playReason(noRegion);
        AccessCheckResponse response = entitlementService.explain(noRegion, GAME_ID, AUTH_HEADER);

        assertEquals("REGION_BLOCKED", playReason);
        assertEquals(playReason, response.reasonCode());
        assertCondition(response, 3, "REGION", false, "No region on your account");
    }

    /**
     * Plays, then explains, for {@link #US_USER}, and asserts both answer the same.
     *
     * @param expectedReason the reason code both must give, or null for allowed
     * @return the explanation, for further checks
     */
    private AccessCheckResponse assertAgrees(String expectedReason) {
        String playReason = playReason(US_USER);
        AccessCheckResponse response = entitlementService.explain(US_USER, GAME_ID, AUTH_HEADER);
        assertEquals(expectedReason, playReason, "play");
        assertEquals(expectedReason, response.reasonCode(), "explain");
        assertEquals(expectedReason == null, response.allowed());
        return response;
    }

    /** Gives user 42 an unexpired override for {@link #GAME_ID}, ending December 15, 2026. */
    private void givenOverride() {
        EntitlementOverride override = new EntitlementOverride(42L, GAME_ID, "Support case",
                Instant.parse("2026-12-15T12:00:00Z"), 1L, NOW.minus(Duration.ofDays(1)));
        when(entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(42L, GAME_ID, NOW)).thenReturn(true);
        when(entitlementOverrideRepository.findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc(42L, GAME_ID, NOW))
                .thenReturn(Optional.of(override));
    }

    /**
     * Asks the real play decision for this user and {@link #GAME_ID}.
     *
     * @param user the caller
     * @return the reason code's name when startSession is denied, or null when it is granted
     */
    private String playReason(CurrentUser user) {
        try {
            entitlementService.startSession(user, GAME_ID, DEVICE, AUTH_HEADER);
            return null;
        } catch (PlayDeniedException denied) {
            return denied.getReasonCode().name();
        }
    }

    /**
     * @param response an explain answer
     * @return the keys of the conditions that did not pass, in the order given
     */
    private static List<String> failedKeys(AccessCheckResponse response) {
        List<String> failed = new ArrayList<>();
        for (AccessCondition condition : response.conditions()) {
            if (!condition.passed()) {
                failed.add(condition.key());
            }
        }
        return failed;
    }

    /** Asserts the answer has exactly the five keys in the fixed order. */
    private static void assertKeysInOrder(AccessCheckResponse response) {
        List<String> keys = new ArrayList<>();
        for (AccessCondition condition : response.conditions()) {
            keys.add(condition.key());
        }
        assertEquals(KEYS_IN_ORDER, keys);
    }

    /** Asserts the condition at this position has this key, result and exact detail. */
    private static void assertCondition(AccessCheckResponse response, int index, String key, boolean passed,
                                        String detail) {
        AccessCondition condition = response.conditions().get(index);
        assertEquals(key, condition.key());
        assertEquals(passed, condition.passed(), key + " passed");
        assertEquals(detail, condition.detail());
    }

    /**
     * @param tierRank the game's tier
     * @return rules for "Test Game": licensed from a year ago until {@link #LICENSE_END}, in US, EU and UK
     */
    private static CatalogAccessRules openRules(int tierRank) {
        return new CatalogAccessRules(GAME_ID, "Test Game", tierRank,
                NOW.minus(Duration.ofDays(365)), LICENSE_END, List.of("US", "EU", "UK"));
    }

    /** Makes the repository return an ACTIVE subscription to this plan that ends at {@link #PERIOD_END}. */
    private void givenActiveSubscription(Plan plan) {
        Subscription subscription = subscriptionTo(plan);
        subscription.activate(PERIOD_END);
        givenCurrentSubscription(subscription);
    }

    /** Makes the repository return this subscription as user 42's current one. */
    private void givenCurrentSubscription(Subscription subscription) {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(subscription));
    }

    /** Makes the repository find no current subscription for user 42. */
    private void givenNoSubscription() {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.empty());
    }

    /** Gives user 42 this many open sessions, each last seen 60 seconds ago (so active). */
    private void givenActiveSessions(int count) {
        List<PlaySession> sessions = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            sessions.add(new PlaySession(42L, PROFILE_ID, 100L + i, "Other Game", DEVICE, NOW.minusSeconds(60)));
        }
        when(playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(42L)).thenReturn(sessions);
    }

    /** @return a PENDING MONTHLY subscription of user 42 to this plan, created a day before NOW */
    private static Subscription subscriptionTo(Plan plan) {
        return new Subscription(42L, plan, BillingInterval.MONTHLY, "USD",
                NOW.minus(Duration.ofDays(1)), "2026-12", NOW.minus(Duration.ofDays(1)));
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
}
