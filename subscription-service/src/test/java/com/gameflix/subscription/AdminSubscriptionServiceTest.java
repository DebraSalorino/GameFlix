package com.gameflix.subscription;

import com.gameflix.subscription.dto.ActiveSessionResponse;
import com.gameflix.subscription.dto.AdminSubscriptionView;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.OverrideRequest;
import com.gameflix.subscription.dto.OverrideResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AdminSubscriptionService}: an account's subscription view, cancelling a
 * subscription as administrator, and creating and listing entitlement overrides (run
 * 21-admin-accounts, spec.md AC-2; idea.md "Done when" 3 and 5; docs/SPEC-R2.md sections 7.3 and
 * 7.9; REQ-ADM-017 to 023).
 *
 * <p>Where it sits: no Spring and no database. {@link SubscriptionService},
 * {@link EntitlementService}, {@link EntitlementOverrideRepository} and {@link AuditService} are
 * Mockito mocks; the clock is fixed at {@link #NOW}. The user-facing rules (for example section 7.3,
 * "only an active subscription can be canceled") are SubscriptionService's own and tested in
 * {@link SubscriptionServiceTest}; here they answer as the mock is told.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
// @MockitoSettings(LENIENT): setUp prepares answers (save gives an id) that a test which is refused
// early never reaches; lenient means an unused answer is not an error.
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminSubscriptionServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The administrator, and the actor the audit rows must name.
    private static final CurrentUser ADMIN = new CurrentUser(1L, "ADMIN", "US", null);
    private static final AuditActor ADMIN_ACTOR = new AuditActor(1L, "ADMIN");

    // The account the administrator works on, and how the user-facing methods are asked about it.
    private static final Long USER_ID = 12L;
    private static final CurrentUser ACCOUNT_AS_USER = new CurrentUser(USER_ID, "USER", null, null);

    // The id the next saved override gets.
    private static final Long OVERRIDE_ID = 70L;

    // The example override expiry of idea.md.
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-20T00:00:00Z");

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private EntitlementService entitlementService;

    @Mock
    private EntitlementOverrideRepository overrideRepository;

    @Mock
    private AuditService auditService;

    private AdminSubscriptionService adminSubscriptionService;

    /**
     * Builds the service with the mocks and a clock that always says {@link #NOW}; a saved override
     * gets id {@link #OVERRIDE_ID}, as the database would give it.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        adminSubscriptionService = new AdminSubscriptionService(subscriptionService, entitlementService,
                overrideRepository, auditService, fixedClock);
        when(overrideRepository.save(any(EntitlementOverride.class))).thenAnswer(invocation -> {
            EntitlementOverride saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", OVERRIDE_ID);
            return saved;
        });
    }

    // ------------------------------------------------------------------ account view

    /**
     * Rule AC-2 (idea.md "Behavior", Subscription): the account view combines the current
     * subscription, the invoices, the active sessions and the overrides, asked for as the user.
     * Sends: getAccountView(12) where each user-facing method returns one item and the repository
     * one override.
     * Expects: the view holds that subscription, invoice, session and override (override id 5);
     * getCurrentSubscription and listInvoices asked with CurrentUser(12, USER, null, null).
     */
    @Test
    void getAccountView_withSubscription_combinesEverything() {
        CurrentSubscriptionResponse current = subscription("ACTIVE");
        InvoiceResponse invoice = new InvoiceResponse(3L, "INITIAL", new BigDecimal("9.99"), "USD", "PAID", NOW);
        ActiveSessionResponse session = new ActiveSessionResponse(4L, 9L, "Frost Harbor", NOW, NOW, 20L, "Browser");
        when(subscriptionService.getCurrentSubscription(any(CurrentUser.class))).thenReturn(current);
        when(subscriptionService.listInvoices(any(CurrentUser.class))).thenReturn(List.of(invoice));
        when(entitlementService.listActiveSessions(any(CurrentUser.class))).thenReturn(List.of(session));
        when(overrideRepository.findByUserIdOrderByCreatedAtDescIdDesc(USER_ID))
                .thenReturn(List.of(storedOverride(5L, NOW.minus(Duration.ofDays(1)))));

        AdminSubscriptionView view = adminSubscriptionService.getAccountView(USER_ID);

        assertSame(current, view.subscription());
        assertEquals(List.of(invoice), view.invoices());
        assertEquals(List.of(session), view.sessions());
        assertEquals(1, view.overrides().size());
        assertEquals(5L, view.overrides().get(0).overrideId());
        verify(subscriptionService).getCurrentSubscription(ACCOUNT_AS_USER);
        verify(subscriptionService).listInvoices(ACCOUNT_AS_USER);
    }

    /**
     * Rule AC-2 (spec.md contract): an account with no current subscription still has a view; the
     * 404 "No active subscription" becomes subscription null.
     * Sends: getAccountView(12) where getCurrentSubscription throws ApiException 404 and there is
     * one invoice and no sessions or overrides.
     * Expects: no exception; subscription null; the invoice still listed; sessions and overrides empty.
     */
    @Test
    void getAccountView_withoutSubscription_hasNullSubscription() {
        InvoiceResponse invoice = new InvoiceResponse(3L, "INITIAL", new BigDecimal("9.99"), "USD", "PAID", NOW);
        when(subscriptionService.getCurrentSubscription(any(CurrentUser.class)))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "No active subscription"));
        when(subscriptionService.listInvoices(any(CurrentUser.class))).thenReturn(List.of(invoice));
        when(entitlementService.listActiveSessions(any(CurrentUser.class))).thenReturn(List.of());
        when(overrideRepository.findByUserIdOrderByCreatedAtDescIdDesc(USER_ID)).thenReturn(List.of());

        AdminSubscriptionView view = adminSubscriptionService.getAccountView(USER_ID);

        assertNull(view.subscription());
        assertEquals(List.of(invoice), view.invoices());
        assertTrue(view.sessions().isEmpty());
        assertTrue(view.overrides().isEmpty());
    }

    /**
     * Rule (run 21 review): only "no subscription" (404) becomes a null subscription; any other
     * refusal is a real error and is not hidden.
     * Sends: getAccountView(12) while getCurrentSubscription throws ApiException 409.
     * Expects: that ApiException (409) is thrown.
     */
    @Test
    void getAccountView_otherRefusal_isNotHidden() {
        when(subscriptionService.getCurrentSubscription(any(CurrentUser.class)))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "Something else"));

        ApiException thrown = assertThrows(ApiException.class, () -> adminSubscriptionService.getAccountView(USER_ID));

        assertEquals(HttpStatus.CONFLICT, thrown.getStatus());
    }

    // ------------------------------------------------------------------ cancel

    /**
     * Rule AC-2 (SPEC-R2 7.3 and 7.9): the administrator's cancel uses the user's own rule for
     * that account and is audited.
     * Sends: cancel(admin, 12) where SubscriptionService.cancel returns subscription 55, CANCELED.
     * Expects: SubscriptionService.cancel asked for user 12; the answer is the CANCELED subscription;
     * one audit row SUBSCRIPTION_CANCELED, resource SUBSCRIPTION "55", before {"status":"ACTIVE"},
     * after {"status":"CANCELED"}, by the administrator.
     */
    @Test
    void cancel_delegatesAndAudits() {
        CurrentSubscriptionResponse canceled = subscription("CANCELED");
        when(subscriptionService.cancel(any(CurrentUser.class))).thenReturn(canceled);

        CurrentSubscriptionResponse result = adminSubscriptionService.cancel(ADMIN, USER_ID);

        assertEquals("CANCELED", result.status());
        ArgumentCaptor<CurrentUser> asked = ArgumentCaptor.forClass(CurrentUser.class);
        verify(subscriptionService).cancel(asked.capture());
        assertEquals(USER_ID, asked.getValue().userId(), "the account's subscription is canceled, not the admin's");

        AuditCall audit = onlyAudit("SUBSCRIPTION", "55");
        assertEquals("SUBSCRIPTION_CANCELED", audit.action);
        assertEquals("ACTIVE", String.valueOf(audit.before.get("status")));
        assertEquals("CANCELED", String.valueOf(audit.after.get("status")));
    }

    /**
     * Rule AC-2 (SPEC-R2 7.3): a subscription that is not ACTIVE cannot be canceled; the 409 reaches
     * the caller and nothing is audited.
     * Sends: cancel(admin, 12) where SubscriptionService.cancel throws ApiException 409
     * "Only an active subscription can be canceled".
     * Expects: ApiException 409 with that message; auditService.record never called.
     */
    @Test
    void cancel_notActive_is409WithoutAudit() {
        when(subscriptionService.cancel(any(CurrentUser.class)))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "Only an active subscription can be canceled"));

        ApiException refused = assertThrows(ApiException.class,
                () -> adminSubscriptionService.cancel(ADMIN, USER_ID));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("Only an active subscription can be canceled", refused.getMessage());
        verifyNoAudit();
    }

    // ------------------------------------------------------------------ overrides

    /**
     * Rule AC-2 (idea.md "Behavior", overrides; SPEC-R2 7.9): an override is saved with the
     * administrator as its creator and audited.
     * Sends: createOverride(admin, {userId 12, gameId 9, "Goodwill after outage", 2026-12-20Z}).
     * Expects: one saved override with those values, createdBy 1 and createdAt NOW; the answer has
     * overrideId 70 and createdBy 1; one audit row OVERRIDE_CREATED, resource OVERRIDE "70", whose
     * after names userId, gameId, reason and expiresAt.
     */
    @Test
    void createOverride_savesWithCreatorAndAudits() {
        OverrideRequest request = new OverrideRequest(USER_ID, 9L, "Goodwill after outage", EXPIRES_AT);

        OverrideResponse response = adminSubscriptionService.createOverride(ADMIN, request);

        ArgumentCaptor<EntitlementOverride> saved = ArgumentCaptor.forClass(EntitlementOverride.class);
        verify(overrideRepository, times(1)).save(saved.capture());
        EntitlementOverride override = saved.getValue();
        assertEquals(USER_ID, override.getUserId());
        assertEquals(9L, override.getGameId());
        assertEquals("Goodwill after outage", override.getReason());
        assertEquals(EXPIRES_AT, override.getExpiresAt());
        assertEquals(1L, override.getCreatedBy());
        assertEquals(NOW, override.getCreatedAt());

        assertEquals(OVERRIDE_ID, response.overrideId());
        assertEquals(1L, response.createdBy());
        assertEquals(EXPIRES_AT, response.expiresAt());

        AuditCall audit = onlyAuditAfter("OVERRIDE", "70");
        assertEquals("OVERRIDE_CREATED", audit.action);
        assertEquals("12", String.valueOf(audit.after.get("userId")));
        assertEquals("9", String.valueOf(audit.after.get("gameId")));
        assertEquals("Goodwill after outage", String.valueOf(audit.after.get("reason")));
        assertTrue(audit.after.containsKey("expiresAt"), "after names expiresAt");
    }

    /**
     * Rule AC-2 (idea.md "Behavior": a past expiresAt is refused).
     * Sends: createOverride(admin, request expiring one day before NOW).
     * Expects: ApiException 400 "The override must expire in the future"; nothing saved or audited.
     */
    @Test
    void createOverride_pastExpiry_is400() {
        OverrideRequest request = new OverrideRequest(USER_ID, 9L, "Goodwill after outage",
                NOW.minus(Duration.ofDays(1)));

        ApiException refused = assertThrows(ApiException.class,
                () -> adminSubscriptionService.createOverride(ADMIN, request));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("The override must expire in the future", refused.getMessage());
        verify(overrideRepository, never()).save(any(EntitlementOverride.class));
        verifyNoAudit();
    }

    /**
     * EDGE CASE (spec.md contract: "not after now"): an override expiring exactly now is refused.
     * Sends: createOverride(admin, request expiring at NOW).
     * Expects: ApiException 400 "The override must expire in the future"; nothing saved or audited.
     */
    @Test
    void createOverride_expiringNow_is400() {
        OverrideRequest request = new OverrideRequest(USER_ID, 9L, "Goodwill after outage", NOW);

        ApiException refused = assertThrows(ApiException.class,
                () -> adminSubscriptionService.createOverride(ADMIN, request));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("The override must expire in the future", refused.getMessage());
        verify(overrideRepository, never()).save(any(EntitlementOverride.class));
        verifyNoAudit();
    }

    /**
     * Rule AC-2 (idea.md "Behavior": GET /api/v1/admin/overrides?userId=12): overrides are listed
     * newest first, in the order the repository's ordered query gives.
     * Sends: listOverrides(12) where findByUserIdOrderByCreatedAtDescIdDesc(12) returns override 8
     * (created yesterday) then 6 (created a week ago).
     * Expects: two responses, ids 8 then 6, with their userId, gameId, reason and createdBy.
     */
    @Test
    void listOverrides_newestFirst() {
        when(overrideRepository.findByUserIdOrderByCreatedAtDescIdDesc(USER_ID)).thenReturn(List.of(
                storedOverride(8L, NOW.minus(Duration.ofDays(1))),
                storedOverride(6L, NOW.minus(Duration.ofDays(7)))));

        List<OverrideResponse> overrides = adminSubscriptionService.listOverrides(USER_ID);

        assertEquals(2, overrides.size());
        assertEquals(8L, overrides.get(0).overrideId());
        assertEquals(6L, overrides.get(1).overrideId());
        assertEquals(USER_ID, overrides.get(0).userId());
        assertEquals(9L, overrides.get(0).gameId());
        assertEquals("Goodwill after outage", overrides.get(0).reason());
        assertEquals(1L, overrides.get(0).createdBy());
    }

    // ------------------------------------------------------------------ helpers

    /** One captured call to auditService.record. */
    private record AuditCall(String action, Map<String, Object> before, Map<String, Object> after) {
    }

    /**
     * Checks that auditService.record was called exactly once, by the administrator, with a
     * SUCCESS outcome, the given resource and both before and after values.
     *
     * @return the action and the before and after maps of that one call
     */
    private AuditCall onlyAudit(String resourceType, String resourceId) {
        AuditCall call = onlyAuditAfter(resourceType, resourceId);
        assertNotNull(call.before, "before values are recorded");
        return call;
    }

    /**
     * Checks that auditService.record was called exactly once, by the administrator, with a
     * SUCCESS outcome, the given resource and after values (before may be null for a creation).
     *
     * @return the action and the before and after maps of that one call
     */
    private AuditCall onlyAuditAfter(String resourceType, String resourceId) {
        ArgumentCaptor<String> action = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), action.capture(), eq(resourceType), eq(resourceId),
                eq(AuditOutcome.SUCCESS), before.capture(), after.capture());
        assertNotNull(after.getValue(), "after values are recorded");
        return new AuditCall(action.getValue(), before.getValue(), after.getValue());
    }

    /** Checks that no audit row was written. */
    private void verifyNoAudit() {
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    /** @return subscription 55 (tier 2, monthly, USD) with the given status, as GET /current shows it */
    private static CurrentSubscriptionResponse subscription(String status) {
        return new CurrentSubscriptionResponse(55L, "Standard", 2, status, "MONTHLY", "USD",
                Instant.parse("2027-01-08T12:00:00Z"), 2, true, null, null, "VALID", null);
    }

    /**
     * An override of game 9 for user 12 by administrator 1, expiring at {@link #EXPIRES_AT}, as the
     * database returns it.
     */
    private static EntitlementOverride storedOverride(Long id, Instant createdAt) {
        EntitlementOverride override = new EntitlementOverride(USER_ID, 9L, "Goodwill after outage", EXPIRES_AT, 1L,
                createdAt);
        ReflectionTestUtils.setField(override, "id", id);
        return override;
    }
}
