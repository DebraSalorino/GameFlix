package com.gameflix.subscription;

import static org.mockito.Mockito.when;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import com.gameflix.subscription.dto.AuditPageResponse;
import com.gameflix.subscription.dto.AuditEntryResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link AuditService} (run 03-audit-and-correlation, acceptance criteria AC-1 and
 * AC-2; SPEC-R2 section 3.2; REQ-ADM-024).
 *
 * <p>Where it sits: no Spring context and no database. The repository is a Mockito mock, the clock
 * is fixed so the stored time is known, and the JSON mapper is a real Jackson 3 mapper. A fake
 * "current request" is put into {@link RequestContextHolder} with the two attributes that
 * {@link CorrelationIdFilter} would have set, so the service can read them as in production.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    /** The instant the fixed clock always returns. */
    private static final Instant FIXED_NOW = Instant.parse("2026-12-07T10:15:30Z");

    // @Mock: a stand-in repository; the test inspects what was passed to save().
    @Mock
    private AuditLogRepository repository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private AuditService auditService;

    /**
     * Builds the service and puts a fake current request (correlation id and source address
     * already resolved by the filter) into RequestContextHolder.
     */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        auditService = new AuditService(repository, fixedClock, jsonMapper);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE, "corr-123");
        request.setAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE, "203.0.113.7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** Removes the fake request so it cannot leak into another test. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Rule AC-1: record(...) saves exactly one entry with every field filled in.
     * Sends: admin 1, GAME_UPDATED on GAME 7, SUCCESS, before {"title":"Old"}, after {"title":"New"}.
     * Expects: one saved AuditLogEntry with the fixed time, the actor, the action and resource, the
     * outcome, the request's source address and correlation id, and both maps as JSON.
     */
    @Test
    void record_savesEntryWithEveryField() {
        auditService.record(new AuditActor(1L, "ADMIN"), "GAME_UPDATED", "GAME", "7",
                AuditOutcome.SUCCESS, Map.of("title", "Old"), Map.of("title", "New"));

        ArgumentCaptor<AuditLogEntry> captor = ArgumentCaptor.forClass(AuditLogEntry.class);
        verify(repository, times(1)).save(captor.capture());
        AuditLogEntry saved = captor.getValue();

        assertEquals(FIXED_NOW, saved.getOccurredAt());
        assertEquals(1L, saved.getActorUserId());
        assertEquals("ADMIN", saved.getActorRole());
        assertEquals("GAME_UPDATED", saved.getAction());
        assertEquals("GAME", saved.getResourceType());
        assertEquals("7", saved.getResourceId());
        assertEquals(AuditOutcome.SUCCESS, saved.getOutcome());
        assertEquals("203.0.113.7", saved.getSourceIp());
        assertEquals("corr-123", saved.getCorrelationId());

        // Compare JSON by meaning, not by spacing.
        JsonNode expectedBefore = jsonMapper.readTree("{\"title\":\"Old\"}");
        JsonNode expectedAfter = jsonMapper.readTree("{\"title\":\"New\"}");
        assertEquals(expectedBefore, jsonMapper.readTree(saved.getBeforeJson()));
        assertEquals(expectedAfter, jsonMapper.readTree(saved.getAfterJson()));
    }

    /**
     * Rule AC-2: a before map with a secret-looking key is refused and nothing is stored.
     * Sends: before {"passwordHash": "..."}.
     * Expects: IllegalArgumentException, and repository.save is never called.
     */
    @Test
    void record_withPasswordHashInBefore_throwsAndSavesNothing() {
        Map<String, Object> before = Map.of("passwordHash", "{bcrypt}$2a$12$abc");

        assertThrows(IllegalArgumentException.class, () -> auditService.record(
                new AuditActor(1L, "ADMIN"), "USER_UPDATED", "USER", "9",
                AuditOutcome.SUCCESS, before, Map.of("email", "a@example.com")));

        verify(repository, never()).save(any());
    }

    /**
     * Rule AC-2: the after map is checked too.
     * Sends: after {"refreshToken": "..."}.
     * Expects: IllegalArgumentException, and repository.save is never called.
     */
    @Test
    void record_withTokenInAfter_throwsAndSavesNothing() {
        Map<String, Object> after = Map.of("refreshToken", "abc.def.ghi");

        assertThrows(IllegalArgumentException.class, () -> auditService.record(
                new AuditActor(1L, "ADMIN"), "USER_UPDATED", "USER", "9",
                AuditOutcome.SUCCESS, Map.of("email", "a@example.com"), after));

        verify(repository, never()).save(any());
    }

    /**
     * Rule AC-2 (any letter case; "secret" is also refused).
     * Sends: after {"JWT_SECRET": "..."}.
     * Expects: IllegalArgumentException, and repository.save is never called.
     */
    @Test
    void record_withSecretInAnyCase_throwsAndSavesNothing() {
        Map<String, Object> after = new HashMap<>();
        after.put("JWT_SECRET", "x");

        assertThrows(IllegalArgumentException.class, () -> auditService.record(
                AuditActor.system(), "CONFIG_CHANGED", "CONFIG", "1",
                AuditOutcome.SUCCESS, null, after));

        verify(repository, never()).save(any());
    }

    /**
     * Rule SPEC-R2 3.2: a scheduled job has no request and no user; the entry still saves.
     * Sends: the system actor with no current request and null before/after maps.
     * Expects: actor id null, role SYSTEM, correlation id and source address null, both JSON null.
     */
    @Test
    void record_systemActorWithoutRequest_savesNullsWhereUnknown() {
        RequestContextHolder.resetRequestAttributes();

        auditService.record(AuditActor.system(), "SCHEDULED_CLEANUP", "JOB", "nightly",
                AuditOutcome.SUCCESS, null, null);

        ArgumentCaptor<AuditLogEntry> captor = ArgumentCaptor.forClass(AuditLogEntry.class);
        verify(repository, times(1)).save(captor.capture());
        AuditLogEntry saved = captor.getValue();

        assertEquals(FIXED_NOW, saved.getOccurredAt());
        assertNull(saved.getActorUserId());
        assertEquals("SYSTEM", saved.getActorRole());
        assertNull(saved.getCorrelationId());
        assertNull(saved.getSourceIp());
        assertNull(saved.getBeforeJson());
        assertNull(saved.getAfterJson());
    }

    /**
     * Rule (review of run 03): secrets are refused at any depth, not only top-level keys.
     * Sends: after = {"user": {"passwordHash": "x"}}.
     * Expects: IllegalArgumentException and nothing saved.
     */
    @Test
    void record_withNestedSecret_throwsAndSavesNothing() {
        Map<String, Object> nested = new HashMap<>();
        nested.put("user", Map.of("passwordHash", "x"));

        assertThrows(IllegalArgumentException.class, () -> auditService.record(
                new AuditActor(1L, "ADMIN"), "USER_UPDATED", "USER", "9", AuditOutcome.SUCCESS, null, nested));

        verify(repository, never()).save(any());
    }

    /**
     * Rule (review of run 03): every entry needs an actor.
     * Sends: record(...) with a null actor.
     * Expects: IllegalArgumentException and nothing saved.
     */
    @Test
    void record_withoutActor_throwsAndSavesNothing() {
        assertThrows(IllegalArgumentException.class, () -> auditService.record(
                null, "GAME_UPDATED", "GAME", "7", AuditOutcome.SUCCESS, null, null));

        verify(repository, never()).save(any());
    }

    /**
     * Rule (SPEC-R2 3.2): the admin page lists entries newest first, copying every column.
     * Sends: listPage(1, 2) with the repository returning one entry on page 1 of a 3-entry log.
     * Expects: the repository asked for page 1 of size 2 newest first, and every field copied.
     */
    @Test
    void listPage_asksNewestFirstAndCopiesEveryField() {
        AuditLogEntry entry = new AuditLogEntry(FIXED_NOW, 1L, "ADMIN", "GAME_UPDATED", "GAME", "7",
                AuditOutcome.DENIED, "203.0.113.7", "corr-123", "{\"a\":1}", "{\"a\":2}");
        when(repository.findAllByOrderByOccurredAtDescIdDesc(PageRequest.of(1, 2)))
                .thenReturn(new PageImpl<>(List.of(entry), PageRequest.of(1, 2), 3));

        AuditPageResponse page = auditService.listPage(1, 2);

        assertEquals(1, page.page());
        assertEquals(2, page.size());
        assertEquals(3, page.totalElements());
        assertEquals(2, page.totalPages());
        AuditEntryResponse row = page.content().get(0);
        assertEquals(FIXED_NOW, row.occurredAt());
        assertEquals(1L, row.actorUserId());
        assertEquals("ADMIN", row.actorRole());
        assertEquals("GAME_UPDATED", row.action());
        assertEquals("GAME", row.resourceType());
        assertEquals("7", row.resourceId());
        assertEquals("DENIED", row.outcome());
        assertEquals("203.0.113.7", row.sourceIp());
        assertEquals("corr-123", row.correlationId());
        assertEquals("{\"a\":1}", row.beforeJson());
        assertEquals("{\"a\":2}", row.afterJson());
    }
}
