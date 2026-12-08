package com.gameflix.subscription;

import com.gameflix.subscription.dto.AccessCheckResponse;
import com.gameflix.subscription.dto.AccessCondition;
import com.gameflix.subscription.dto.ActiveSessionResponse;
import com.gameflix.subscription.dto.CatalogAccessRules;
import com.gameflix.subscription.dto.HeartbeatResponse;
import com.gameflix.subscription.dto.StartedSessionResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * Since run 34 it also explains the decision without playing ({@link #explain}).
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

    /** How often the playing page sends a heartbeat (docs/SPEC-R2.md sections 7.6 and 8.5). */
    public static final int HEARTBEAT_INTERVAL_SECONDS = 60;

    private final CatalogClient catalogClient;
    private final SubscriptionRepository subscriptionRepository;
    private final PlanRepository planRepository;
    private final PlaySessionRepository playSessionRepository;
    private final Clock clock;
    private final long staleSeconds;
    private final EntitlementOverrideRepository entitlementOverrideRepository;
    private final RegionCurrencyRepository regionCurrencyRepository;

    // "December 21, 2026": the explanation's dates, in UTC, with English month names (run 34).
    private static final DateTimeFormatter LONG_DATE =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC);

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(EntitlementService.class);

    /**
     * @param catalogClient          fetches a game's access rules from Catalog
     * @param subscriptionRepository reads the user's subscription
     * @param planRepository         finds the plan named in the TIER_TOO_LOW message
     * @param playSessionRepository  reads, creates and ends play sessions
     * @param clock                  tells the time; tests pass a fixed clock
     * @param staleSeconds           a session not seen for this many seconds no longer counts,
     *                               from {@code gameflix.session.stale-seconds} (default 180, D-21)
     * @param entitlementOverrideRepository support overrides for one user and one game (run 19)
     * @param regionCurrencyRepository the regions' readable names, for the explanation (run 34)
     */
    // @Value: copies a property from application.properties into the parameter.
    public EntitlementService(CatalogClient catalogClient,
                              SubscriptionRepository subscriptionRepository,
                              PlanRepository planRepository,
                              PlaySessionRepository playSessionRepository,
                              Clock clock,
                              @Value("${gameflix.session.stale-seconds}") long staleSeconds,
                              EntitlementOverrideRepository entitlementOverrideRepository,
                              RegionCurrencyRepository regionCurrencyRepository) {
        this.catalogClient = catalogClient;
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
        this.playSessionRepository = playSessionRepository;
        this.clock = clock;
        this.staleSeconds = staleSeconds;
        this.entitlementOverrideRepository = entitlementOverrideRepository;
        this.regionCurrencyRepository = regionCurrencyRepository;
    }

    /**
     * Runs the access decision and, if every condition passes, starts a play session for the
     * selected profile, then records the play in Catalog's history (docs/SPEC-R2.md section 7.6).
     *
     * @param user                the caller, from the verified token (it must carry a profile)
     * @param gameId              the game to play
     * @param device              a short device description, or null
     * @param authorizationHeader the caller's "Bearer ..." header, forwarded to Catalog
     * @return the new session (the controller answers 201)
     * @throws ApiException        409 without a profile; 404 if Catalog has no such game; 503 if
     *                             Catalog cannot answer
     * @throws PlayDeniedException 403 with the reason code of the first failed condition
     */
    public StartedSessionResponse startSession(CurrentUser user, Long gameId, String device, String authorizationHeader) {
        Instant now = clock.instant();

        // A session belongs to a profile (REQ-ACC-039): choose one first.
        if (user.profileId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "Choose a profile first");
        }

        // Step 0: the game's rules. If Catalog is down this throws 503 and nothing below runs, so
        // nothing is ever granted without the rules.
        CatalogAccessRules rules = catalogClient.getAccessRules(gameId, authorizationHeader);

        // Conditions 1 to 4 (subscription, tier, license, region); the same check as a heartbeat.
        Plan plan = checkConditionsOneToFour(user, rules, now);

        // Condition 5: fewer active sessions than the plan allows (only when starting).
        if (!underSessionLimit(user, plan, now)) {
            throw new PlayDeniedException(ReasonCode.SESSION_LIMIT, sessionLimitMessage(sessionLimit(plan)));
        }

        // All five passed: record the session. Its title is copied so listing needs no Catalog call.
        PlaySession session = playSessionRepository.save(
                new PlaySession(user.userId(), user.profileId(), gameId, rules.title(), device, now));

        // Add the play to the profile's history in Catalog (REQ-CAT-008). Playing must not depend
        // on it: a failure is only logged.
        try {
            catalogClient.recordPlay(gameId, authorizationHeader);
        } catch (RuntimeException historyFailed) {
            log.warn("Play history could not be recorded for session {}: {}", session.getId(),
                    historyFailed.getClass().getSimpleName());
        }
        return new StartedSessionResponse(session.getId(), session.getGameId(), session.getGameTitle(),
                session.getStartedAt(), HEARTBEAT_INTERVAL_SECONDS);
    }

    /**
     * A heartbeat from the playing page (docs/SPEC-R2.md section 7.6; REQ-ENT-015 to 017): the
     * session must still be open and active, and conditions 1 to 4 are checked again, so a
     * subscription that ran out or a game that left the catalog ends the session. The only change
     * a successful heartbeat makes is {@code lastSeenAt} (rule E-6).
     *
     * @param user                the caller
     * @param sessionId           the session
     * @param authorizationHeader the caller's "Bearer ..." header, forwarded to Catalog
     * @return the session id and the new last-seen time
     * @throws ApiException        404 unknown; 403 not the owner; 409 "This session has ended";
     *                             503 Catalog cannot answer (the session is left as it is)
     * @throws PlayDeniedException 403: the session is ended with that reason code
     */
    public HeartbeatResponse heartbeat(CurrentUser user, Long sessionId, String authorizationHeader) {
        Instant now = clock.instant();
        Optional<PlaySession> found = playSessionRepository.findById(sessionId);
        if (found.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Session not found");
        }
        PlaySession session = found.get();

        // SECURITY: owner only.
        if (!session.getUserId().equals(user.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "You can only end your own sessions");
        }
        // An ended or stale session cannot be revived by a heartbeat.
        if (!isActive(session, now)) {
            throw new ApiException(HttpStatus.CONFLICT, "This session has ended");
        }

        // The rules again; a 503 here leaves the session untouched.
        CatalogAccessRules rules;
        try {
            rules = catalogClient.getAccessRules(session.getGameId(), authorizationHeader);
        } catch (ApiException catalogAnswer) {
            if (catalogAnswer.getStatus() != HttpStatus.NOT_FOUND) {
                throw catalogAnswer;
            }
            // 404: the game is no longer published at all, so it has left the catalog: end the
            // session like an expired license (run 18 review; D-98).
            session.end(now, ReasonCode.LICENSE_EXPIRED.name());
            playSessionRepository.save(session);
            throw new PlayDeniedException(ReasonCode.LICENSE_EXPIRED, "This game has left the GameFlix catalog.");
        }
        try {
            checkConditionsOneToFour(user, rules, now);
        } catch (PlayDeniedException denied) {
            // Access was lost while playing: end the session with that reason, then answer 403.
            session.end(now, denied.getReasonCode().name());
            playSessionRepository.save(session);
            throw denied;
        }

        session.seen(now);
        playSessionRepository.save(session);
        return new HeartbeatResponse(session.getId(), session.getLastSeenAt());
    }

    /**
     * Closes every open session not seen for the stale time (docs/SPEC-R2.md section 7.6;
     * REQ-ENT-018), with {@code end_reason} STALE. Counting active sessions still uses the
     * read-time rule ({@link #isActive}; D-08), so this only tidies the table. Called by
     * {@link LifecycleJob}.
     *
     * @param now the current moment
     */
    public void closeStale(Instant now) {
        for (PlaySession session : playSessionRepository.findByEndedAtIsNullAndLastSeenAtBefore(now.minusSeconds(staleSeconds))) {
            // Each on its own: one failure does not stop the rest.
            try {
                session.end(now, "STALE");
                playSessionRepository.save(session);
            } catch (RuntimeException failure) {
                log.error("Closing stale session {} failed: {}", session.getId(), failure.getClass().getSimpleName());
            }
        }
    }

    /**
     * Ends every open session of the caller ({@code DELETE /api/v1/sessions}; docs/SPEC-R2.md
     * section 7.6; used later by account deletion).
     *
     * @param user the caller
     */
    public void endAllSessions(CurrentUser user) {
        Instant now = clock.instant();
        for (PlaySession session : playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(user.userId())) {
            // Only active ones: a stale session is left for closeStale to mark STALE (run 18 review).
            if (isActive(session, now)) {
                session.end(now, "USER_ENDED");
                playSessionRepository.save(session);
            }
        }
    }

    /**
     * Conditions 1 to 4 of the access decision (rule E-3): a current subscription that grants
     * access, a plan tier that reaches the game, the game inside its licensing window, and the
     * token's region allowed. Shared by starting a session and by each heartbeat.
     *
     * @param user  the caller
     * @param rules the game's access rules from Catalog
     * @param now   the current moment
     * @return the user's plan (for the session limit), or null when the user plays through an
     *         override without a plan that grants access (then the limit is 1)
     * @throws PlayDeniedException with the reason code of the first condition that fails
     */
    private Plan checkConditionsOneToFour(CurrentUser user, CatalogAccessRules rules, Instant now) {
        Optional<Subscription> foundSubscription =
                subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(user.userId(), CURRENT_STATUSES);
        Subscription subscription = null;
        if (foundSubscription.isPresent()) {
            subscription = foundSubscription.get();
        }
        // The plan counts for the session limit only while it gives access.
        Plan plan = null;
        if (grantsAccess(subscription, now)) {
            plan = subscription.getPlan();
        }

        // Conditions 1 and 2: a current subscription that grants access now (ACTIVE or CANCELED
        // before the period ends, GRACE within 7 days; docs/SPEC-R2.md section 7.1) and a plan tier
        // that reaches the game's tier.
        boolean planCovers = plan != null && tierCovers(plan, rules);
        // SECURITY: only when the plan alone would refuse, an unexpired support override for this
        // very user and this very game lets conditions 1 and 2 pass (docs/SPEC-R2.md section 7.8);
        // the license and region below still apply to everyone.
        if (!planCovers && !hasOverride(user, rules.gameId(), now)) {
            if (plan == null) {
                throw new PlayDeniedException(ReasonCode.NO_SUBSCRIPTION, "Subscribe to play this game.");
            }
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
        return plan;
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
                        session.getStartedAt(), session.getLastSeenAt(), session.getProfileId(), session.getDevice()));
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
            session.end(clock.instant(), "USER_ENDED");
            playSessionRepository.save(session);
        }
    }

    // ------------------------------------------------------------------ the explanation (run 34)

    /**
     * Explains the access decision for one game without playing it (run 34; the game page's
     * "Your access" checklist): all five conditions are evaluated, even after one fails, by the
     * same private methods {@link #startSession} uses (rule E-3). {@code allowed} and
     * {@code reasonCode} are what a play request would answer now: the first failure in the
     * order of docs/SPEC.md section 7.
     *
     * <p>Nothing is written: no session is created or changed and no play is recorded.
     *
     * @param user                the caller (a profile is not needed)
     * @param gameId              the game
     * @param authorizationHeader the caller's "Bearer ..." header, forwarded to Catalog
     * @return the decision and the five conditions, in order
     * @throws ApiException 404 if Catalog has no such published game; 503 if Catalog cannot answer
     */
    public AccessCheckResponse explain(CurrentUser user, Long gameId, String authorizationHeader) {
        Instant now = clock.instant();
        // The game's rules, exactly as for playing: without them nothing can be decided.
        CatalogAccessRules rules = catalogClient.getAccessRules(gameId, authorizationHeader);

        Optional<Subscription> foundSubscription =
                subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(user.userId(), CURRENT_STATUSES);
        Subscription subscription = null;
        if (foundSubscription.isPresent()) {
            subscription = foundSubscription.get();
        }

        // Conditions 1 and 2, read together as checkConditionsOneToFour reads them.
        boolean subscriptionGrants = grantsAccess(subscription, now);
        Plan plan = null;
        if (subscriptionGrants) {
            plan = subscription.getPlan();
        }
        boolean planCovers = plan != null && tierCovers(plan, rules);
        // An override counts only when the plan alone would refuse (docs/SPEC-R2.md section 7.8).
        boolean overrideApplies = !planCovers && hasOverride(user, rules.gameId(), now);
        // Conditions 3, 4 and 5.
        boolean licensed = licenseActive(rules, now);
        boolean regionAllowed = regionPermitted(user, rules);
        int activeSessions = countActiveSessions(user, now);
        // Without a plan and without an override there is no session allowance at all.
        int limit = 0;
        if (plan != null || overrideApplies) {
            limit = sessionLimit(plan);
        }
        boolean sessionFree = activeSessions < limit;

        List<AccessCondition> conditions = new ArrayList<>();
        conditions.add(new AccessCondition("SUBSCRIPTION", subscriptionGrants || overrideApplies,
                subscriptionDetail(subscription, subscriptionGrants, overrideApplies, user, rules, now)));
        conditions.add(new AccessCondition("PLAN", planCovers || overrideApplies,
                planDetail(plan, planCovers, overrideApplies, user, rules, now)));
        conditions.add(new AccessCondition("AVAILABILITY", licensed, availabilityDetail(rules, licensed, now)));
        conditions.add(new AccessCondition("REGION", regionAllowed, regionDetail(user, regionAllowed)));
        conditions.add(new AccessCondition("SESSIONS", sessionFree, activeSessions + " of " + limit + " in use"));

        // The first failure in the fixed order decides the reason code, as in a play request.
        ReasonCode reason = null;
        if (!planCovers && !overrideApplies) {
            if (plan == null) {
                reason = ReasonCode.NO_SUBSCRIPTION;
            } else {
                reason = ReasonCode.TIER_TOO_LOW;
            }
        } else if (!licensed) {
            reason = ReasonCode.LICENSE_EXPIRED;
        } else if (!regionAllowed) {
            reason = ReasonCode.REGION_BLOCKED;
        } else if (!sessionFree) {
            reason = ReasonCode.SESSION_LIMIT;
        }
        String reasonCode = null;
        if (reason != null) {
            reasonCode = reason.name();
        }
        return new AccessCheckResponse(rules.gameId(), reason == null, reasonCode, conditions);
    }

    /**
     * The SUBSCRIPTION line: "Active until ...", "Canceled; access until ...", "Payment failed;
     * access until ...", "Granted by support until ...", "Payment failed; access ended",
     * "Ended on ..." or "No active subscription". Dates are UTC days; an end moment is the first
     * moment without access.
     */
    private String subscriptionDetail(Subscription subscription, boolean grants, boolean overrideApplies,
                                      CurrentUser user, CatalogAccessRules rules, Instant now) {
        if (grants) {
            if (subscription.getStatus() == SubscriptionStatus.GRACE) {
                return "Payment failed; access until " + LONG_DATE.format(subscription.getGraceStartedAt().plus(GRACE_PERIOD));
            }
            if (subscription.getStatus() == SubscriptionStatus.CANCELED) {
                return "Canceled; access until " + LONG_DATE.format(subscription.getPeriodEnd());
            }
            return "Active until " + LONG_DATE.format(subscription.getPeriodEnd());
        }
        if (overrideApplies) {
            return overrideDetail(user, rules, now);
        }
        // A subscription that no longer gives access: say why, so the page can point to the fix
        // (run 34 review).
        if (subscription != null) {
            SubscriptionStatus status = subscription.getStatus();
            if (status == SubscriptionStatus.GRACE || status == SubscriptionStatus.PAST_DUE) {
                return "Payment failed; access ended";
            }
            if (subscription.getPeriodEnd() != null) {
                // periodEnd is the first moment without access, shown as a UTC date.
                return "Ended on " + LONG_DATE.format(subscription.getPeriodEnd());
            }
        }
        return "No active subscription";
    }

    /**
     * The PLAN line: "Premium covers this game", "Granted by support until ...", "Essential does
     * not include Premium games" or "No plan". Plan names come from the plan table.
     */
    private String planDetail(Plan plan, boolean planCovers, boolean overrideApplies,
                              CurrentUser user, CatalogAccessRules rules, Instant now) {
        if (planCovers) {
            return plan.getName() + " covers this game";
        }
        if (overrideApplies) {
            return overrideDetail(user, rules, now);
        }
        if (plan != null) {
            return plan.getName() + " does not include " + requiredPlanName(rules) + " games";
        }
        return "No plan";
    }

    /**
     * @return "Granted by support until {the latest unexpired override's end}"
     */
    private String overrideDetail(CurrentUser user, CatalogAccessRules rules, Instant now) {
        Optional<EntitlementOverride> override = entitlementOverrideRepository
                .findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc(user.userId(), rules.gameId(), now);
        if (override.isEmpty()) {
            return "Granted by support";
        }
        return "Granted by support until " + LONG_DATE.format(override.get().getExpiresAt());
    }

    /**
     * The AVAILABILITY line: "In the catalog until ...", "Not in the catalog yet" or "Not in the
     * catalog".
     */
    private String availabilityDetail(CatalogAccessRules rules, boolean licensed, Instant now) {
        if (licensed) {
            return "In the catalog until " + LONG_DATE.format(rules.licenseEnd());
        }
        if (rules.licenseStart() != null && now.isBefore(rules.licenseStart())) {
            return "Not in the catalog yet";
        }
        return "Not in the catalog";
    }

    /**
     * The REGION line, with the region's stored name ("the European Union"), or its code when the
     * row has no name.
     */
    private String regionDetail(CurrentUser user, boolean regionAllowed) {
        if (user.region() == null) {
            return "No region on your account";
        }
        String name = user.region();
        Optional<RegionCurrency> region = regionCurrencyRepository.findById(user.region());
        if (region.isPresent() && region.get().getDisplayName() != null) {
            name = region.get().getDisplayName();
        }
        if (regionAllowed) {
            return "Available in " + name;
        }
        return "Not available in " + name;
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
        return countActiveSessions(user, now) < sessionLimit(plan);
    }

    /**
     * @return how many of the user's sessions are active now (shared by condition 5 and the
     *         explanation's SESSIONS line)
     */
    private int countActiveSessions(CurrentUser user, Instant now) {
        int activeSessions = 0;
        for (PlaySession session : playSessionRepository.findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(user.userId())) {
            if (isActive(session, now)) {
                activeSessions = activeSessions + 1;
            }
        }
        return activeSessions;
    }

    /**
     * @param plan the user's plan, or null when playing through an override without one
     * @return how many sessions may run at once: the plan's number, or 1 without a plan
     *         (docs/SPEC-R2.md section 7.8)
     */
    private static int sessionLimit(Plan plan) {
        if (plan == null) {
            return 1;
        }
        return plan.getConcurrentSessions();
    }

    /**
     * The override check of rule E-3 (docs/SPEC-R2.md section 7.8; REQ-ADM-021): does an
     * unexpired support override let this user play this game?
     *
     * @param user   the caller
     * @param gameId the game
     * @param now    the current moment (an override expiring exactly now no longer counts)
     * @return true when one exists
     */
    private boolean hasOverride(CurrentUser user, Long gameId, Instant now) {
        return entitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(user.userId(), gameId, now);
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
