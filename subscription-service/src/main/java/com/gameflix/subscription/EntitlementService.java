package com.gameflix.subscription;

import com.gameflix.subscription.dto.ActiveSessionResponse;
import com.gameflix.subscription.dto.CatalogAccessRules;
import com.gameflix.subscription.dto.StartedSessionResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The access decision ("may this user play this game now?") and the play sessions it creates.
 *
 * <p>Where it sits: {@link SessionController} → <b>EntitlementService</b> →
 * {@link CatalogClient} (the game's rules, over HTTP) and the repositories (subscription, plan,
 * sessions) → database.
 *
 * <p>Satisfies docs/SPEC.md section 7, "Access decision" (M-05: five conditions in order, stop at
 * the first failure, never grant on missing information), the sessions list and end (M-06), and
 * section 11, rules E-3 (one private method per condition; the subscription condition is
 * {@link #grantsAccess}) and E-6 (the active-session rule reads only {@code last_seen_at}).
 */
// @Service: Spring creates one shared instance of this class and injects it where needed.
@Service
public class EntitlementService {

    /**
     * The statuses a "current" subscription can have (docs/SPEC-R2.md section 7.2); a CANCELED one
     * is current only until its period ends, which grantsAccess and SubscriptionService check.
     */
    public static final List<SubscriptionStatus> CURRENT_STATUSES = List.of(SubscriptionStatus.ACTIVE,
            SubscriptionStatus.GRACE, SubscriptionStatus.PAST_DUE, SubscriptionStatus.CANCELED);

    /** How long a GRACE subscription keeps access after a failed renewal (REQ-SUB-021). */
    public static final Duration GRACE_PERIOD = Duration.ofDays(7);

    private final CatalogClient catalogClient;
    private final SubscriptionRepository subscriptionRepository;
    private final PlanRepository planRepository;
    private final PlaySessionRepository playSessionRepository;
    private final Clock clock;
    private final long staleSeconds;

    /**
     * @param catalogClient          fetches a game's access rules from Catalog
     * @param subscriptionRepository reads the user's subscription
     * @param planRepository         finds the plan named in the TIER_TOO_LOW message
     * @param playSessionRepository  reads, creates and ends play sessions
     * @param clock                  tells the time; tests pass a fixed clock
     * @param staleSeconds           a session not seen for this many seconds no longer counts,
     *                               from {@code gameflix.session.stale-seconds} (default 180, D-21)
     */
    // @Value: copies a property from application.properties into the parameter.
    public EntitlementService(CatalogClient catalogClient,
                              SubscriptionRepository subscriptionRepository,
                              PlanRepository planRepository,
                              PlaySessionRepository playSessionRepository,
                              Clock clock,
                              @Value("${gameflix.session.stale-seconds}") long staleSeconds) {
        this.catalogClient = catalogClient;
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
        this.playSessionRepository = playSessionRepository;
        this.clock = clock;
        this.staleSeconds = staleSeconds;
    }

    /**
     * Runs the access decision and, if every condition passes, starts a play session.
     *
     * @param user                the caller, from the verified token
     * @param gameId              the game to play
     * @param authorizationHeader the caller's "Bearer ..." header, forwarded to Catalog
     * @return the new session (the controller answers 201)
     * @throws ApiException        404 if Catalog has no such game; 503 if Catalog cannot answer
     * @throws PlayDeniedException 403 with the reason code of the first failed condition
     */
    public StartedSessionResponse startSession(CurrentUser user, Long gameId, String authorizationHeader) {
        Instant now = clock.instant();

        // Step 0: the game's rules. If Catalog is down this throws 503 and nothing below runs, so
        // nothing is ever granted without the rules.
        CatalogAccessRules rules = catalogClient.getAccessRules(gameId, authorizationHeader);

        // Condition 1: the user's current subscription grants access now (ACTIVE or CANCELED before
        // the period ends, GRACE within 7 days; docs/SPEC-R2.md section 7.1).
        Optional<Subscription> foundSubscription =
                subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(user.userId(), CURRENT_STATUSES);
        Subscription subscription = null;
        if (foundSubscription.isPresent()) {
            subscription = foundSubscription.get();
        }
        if (!grantsAccess(subscription, now)) {
            throw new PlayDeniedException(ReasonCode.NO_SUBSCRIPTION, "Subscribe to play this game.");
        }
        Plan plan = subscription.getPlan();

        // Condition 2: the plan's tier reaches the game's tier.
        if (!tierCovers(plan, rules)) {
            throw new PlayDeniedException(ReasonCode.TIER_TOO_LOW,
                    "This game is included with " + requiredPlanName(rules) + ". Upgrade to play.");
        }

        // Condition 3: the game is inside its licensing window.
        if (!licenseActive(rules, now)) {
            throw new PlayDeniedException(ReasonCode.LICENSE_EXPIRED, "This game has left the GameFlix catalog.");
        }

        // Condition 4: the token's region is one of the game's permitted regions.
        if (!regionPermitted(user, rules)) {
            throw new PlayDeniedException(ReasonCode.REGION_BLOCKED, "This game isn't available in your region.");
        }

        // Condition 5: fewer active sessions than the plan allows.
        if (!underSessionLimit(user, plan, now)) {
            throw new PlayDeniedException(ReasonCode.SESSION_LIMIT, sessionLimitMessage(plan.getConcurrentSessions()));
        }

        // All five passed: record the session. Its title is copied so listing needs no Catalog call.
        PlaySession session = playSessionRepository.save(new PlaySession(user.userId(), gameId, rules.title(), now));
        return new StartedSessionResponse(session.getId(), session.getGameId(), session.getGameTitle(), session.getStartedAt());
    }

    /**
     * The caller's active sessions, newest first (M-06).
     *
     * @param user the caller
     * @return the sessions that still count toward the limit
     */
    public List<ActiveSessionResponse> listActiveSessions(CurrentUser user) {
        Instant now = clock.instant();
        List<ActiveSessionResponse> result = new ArrayList<>();
        // The repository returns open sessions newest first; keep only the ones not stale.
        for (PlaySession session : playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(user.userId())) {
            if (isActive(session, now)) {
                result.add(new ActiveSessionResponse(session.getId(), session.getGameId(), session.getGameTitle(),
                        session.getStartedAt(), session.getLastSeenAt()));
            }
        }
        return result;
    }

    /**
     * Ends one of the caller's sessions (M-06). Ending an already ended session changes nothing.
     *
     * @param user      the caller
     * @param sessionId the session to end
     * @throws ApiException 404 if there is no such session; 403 if it belongs to someone else
     */
    public void endSession(CurrentUser user, Long sessionId) {
        Optional<PlaySession> foundSession = playSessionRepository.findById(sessionId);
        if (foundSession.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Session not found");
        }
        PlaySession session = foundSession.get();

        // SECURITY: owner only. A user may not end someone else's session.
        if (!session.getUserId().equals(user.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "You can only end your own sessions");
        }

        // Keep the first end time if the session was already ended.
        if (session.getEndedAt() == null) {
            session.end(clock.instant());
            playSessionRepository.save(session);
        }
    }

    // ------------------------------------------------------------------ the five conditions (E-3)

    /**
     * Condition 1. The only place that decides whether a subscription lets someone play (rule E-3,
     * REQ-ENT-002; docs/SPEC-R2.md section 7.1): ACTIVE or CANCELED before {@code periodEnd};
     * GRACE before {@code graceStartedAt} + 7 days; nothing else.
     *
     * @param subscription the user's current subscription, or null if there is none
     * @param now          the current moment
     * @return true if the subscription lets the user play now
     */
    public boolean grantsAccess(Subscription subscription, Instant now) {
        if (subscription == null) {
            return false;
        }
        SubscriptionStatus status = subscription.getStatus();

        // ACTIVE, or CANCELED but still paid up: until the period ends (the end itself excluded).
        if (status == SubscriptionStatus.ACTIVE || status == SubscriptionStatus.CANCELED) {
            // Missing information is never a grant.
            if (subscription.getPeriodEnd() == null) {
                return false;
            }
            return subscription.getPeriodEnd().isAfter(now);
        }

        // GRACE: a failed renewal leaves 7 days to fix the payment.
        if (status == SubscriptionStatus.GRACE) {
            if (subscription.getGraceStartedAt() == null) {
                return false;
            }
            return now.isBefore(subscription.getGraceStartedAt().plus(GRACE_PERIOD));
        }

        // PENDING, PAST_DUE, EXPIRED: no access.
        return false;
    }

    /**
     * Condition 2.
     *
     * @return true if the plan's tier is at least the game's tier
     */
    private boolean tierCovers(Plan plan, CatalogAccessRules rules) {
        return plan.getTierRank() >= rules.tierRank();
    }

    /**
     * Condition 3: {@code licenseStart <= now < licenseEnd}.
     *
     * @return true if the game is inside its licensing window
     */
    private boolean licenseActive(CatalogAccessRules rules, Instant now) {
        // Missing dates are never a grant.
        if (rules.licenseStart() == null || rules.licenseEnd() == null) {
            return false;
        }
        boolean started = !now.isBefore(rules.licenseStart());
        boolean notEnded = now.isBefore(rules.licenseEnd());
        return started && notEnded;
    }

    /**
     * Condition 4.
     *
     * @return true if the token's region is in the game's permitted regions
     */
    private boolean regionPermitted(CurrentUser user, CatalogAccessRules rules) {
        // A token without a region, or a game without a region list, is never a grant.
        if (user.region() == null || rules.permittedRegions() == null) {
            return false;
        }
        return rules.permittedRegions().contains(user.region());
    }

    /**
     * Condition 5.
     *
     * @return true if the user's active sessions are fewer than the plan allows
     */
    private boolean underSessionLimit(CurrentUser user, Plan plan, Instant now) {
        int activeSessions = 0;
        for (PlaySession session : playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(user.userId())) {
            if (isActive(session, now)) {
                activeSessions = activeSessions + 1;
            }
        }
        return activeSessions < plan.getConcurrentSessions();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * A session is active when it has not been ended and was seen within the stale window.
     * Rule E-6: only {@code last_seen_at} is read, so a heartbeat can later keep it alive.
     *
     * @param session an open or ended session
     * @param now     the current moment
     * @return true if it counts toward the limit
     */
    private boolean isActive(PlaySession session, Instant now) {
        if (session.getEndedAt() != null) {
            return false;
        }
        Instant staleBefore = now.minusSeconds(staleSeconds);
        return session.getLastSeenAt().isAfter(staleBefore);
    }

    /**
     * @param rules the game's rules
     * @return the name of the cheapest plan that includes the game, for the TIER_TOO_LOW message
     */
    private String requiredPlanName(CatalogAccessRules rules) {
        Optional<Plan> requiredPlan = planRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(rules.tierRank());
        if (requiredPlan.isEmpty()) {
            return "a higher plan";
        }
        return requiredPlan.get().getName();
    }

    /**
     * @param allowed sessions the plan allows
     * @return the SESSION_LIMIT message of docs/SPEC.md section 7, singular or plural
     */
    private String sessionLimitMessage(int allowed) {
        if (allowed == 1) {
            return "Your plan allows 1 person playing at a time. End another session to continue.";
        }
        return "Your plan allows " + allowed + " people playing at once. End another session to continue.";
    }
}
