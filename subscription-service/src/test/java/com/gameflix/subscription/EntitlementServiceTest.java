package com.gameflix.subscription;

import com.gameflix.subscription.dto.CatalogAccessRules;
import com.gameflix.subscription.dto.StartedSessionResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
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
        when(subscriptionRepository.findFirstByUserIdAndStatusOrderByPeriodEndDesc(42L, SubscriptionStatus.ACTIVE))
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
        when(subscriptionRepository.findFirstByUserIdAndStatusOrderByPeriodEndDesc(42L, SubscriptionStatus.ACTIVE))
                .thenReturn(Optional.of(subscription));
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
