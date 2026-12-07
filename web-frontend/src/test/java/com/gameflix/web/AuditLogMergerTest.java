package com.gameflix.web;

import com.gameflix.web.dto.AuditEntry;
import com.gameflix.web.dto.AuditRow;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The merge of the three services' audit logs into one list, newest first, cut into pages (run
 * 22-audit-viewer, spec.md AC-1 and AC-3 and the {@code AuditLogMerger} contract; idea.md
 * "Behavior"; docs/SPEC-R2.md section 8.3; REQ-ADM-024).
 *
 * <p>Where it sits: {@link AdminAuditPageController} fetches each service's rows and hands them
 * to {@link AuditLogMerger#merge}. Here the merger is created directly with hand-made entries.
 * No Spring, no server.
 */
class AuditLogMergerTest {

    /** The latest moment any test entry has; older entries are this minus some seconds. */
    private static final Instant NOON = Instant.parse("2026-12-07T12:00:00Z");

    /** The page size the audit page uses (spec.md: 50 per page). */
    private static final int PAGE_SIZE = 50;

    private final AuditLogMerger merger = new AuditLogMerger();

    /**
     * Rule AC-1 (idea.md "Behavior"): rows from all three services come out in one list, newest
     * first, whichever service they came from.
     * Sends: Auth 10:00 and 12:00, Catalog 11:00, Subscription 11:30, each list oldest first.
     * Expects: 12:00 Auth, 11:30 Subscription, 11:00 Catalog, 10:00 Auth, with their service names.
     */
    @Test
    void merge_ordersAllServicesNewestFirst() {
        Map<String, List<AuditEntry>> byService = new LinkedHashMap<>();
        byService.put("Auth", list(
                entry(1L, Instant.parse("2026-12-07T10:00:00Z"), "ACCOUNT_LOCKED", null),
                entry(2L, Instant.parse("2026-12-07T12:00:00Z"), "ACCOUNT_UNLOCKED", null)));
        byService.put("Catalog", list(entry(7L, Instant.parse("2026-12-07T11:00:00Z"), "GAME_CREATED", null)));
        byService.put("Subscription", list(
                entry(4L, Instant.parse("2026-12-07T11:30:00Z"), "OVERRIDE_CREATED", null)));

        List<AuditRow> rows = merger.merge(byService, 0, PAGE_SIZE);

        assertEquals(4, rows.size());
        assertRow(rows.get(0), "Auth", "ACCOUNT_UNLOCKED");
        assertRow(rows.get(1), "Subscription", "OVERRIDE_CREATED");
        assertRow(rows.get(2), "Catalog", "GAME_CREATED");
        assertRow(rows.get(3), "Auth", "ACCOUNT_LOCKED");
    }

    /**
     * Rule (spec.md, AuditLogMerger contract): entries with the same time are ordered by service
     * name, then by id from highest to lowest, so the order never changes between page loads.
     * Sends: four entries at the same moment: Catalog 5, Auth 3, Subscription 1, Auth 9.
     * Expects: Auth 9, Auth 3, Catalog 5, Subscription 1.
     */
    @Test
    void merge_equalTimes_orderByServiceThenIdDescending() {
        Map<String, List<AuditEntry>> byService = new LinkedHashMap<>();
        byService.put("Catalog", list(entry(5L, NOON, "C5", null)));
        byService.put("Subscription", list(entry(1L, NOON, "S1", null)));
        byService.put("Auth", list(entry(3L, NOON, "A3", null), entry(9L, NOON, "A9", null)));

        List<AuditRow> rows = merger.merge(byService, 0, PAGE_SIZE);

        assertEquals(4, rows.size());
        assertRow(rows.get(0), "Auth", "A9");
        assertRow(rows.get(1), "Auth", "A3");
        assertRow(rows.get(2), "Catalog", "C5");
        assertRow(rows.get(3), "Subscription", "S1");
    }

    /**
     * Rule AC-1 (idea.md "Done when" 2): page 1 is exactly rows 51 to 100 of the merged list.
     * Sends: 120 entries (id n is n seconds before noon) spread over the three services; page 1,
     * size 50.
     * Expects: 50 rows, ids 51 to 100 in that order.
     */
    @Test
    void merge_pageOne_isRows51To100() {
        Map<String, List<AuditEntry>> byService = spreadOverServices(120);

        List<AuditRow> rows = merger.merge(byService, 1, PAGE_SIZE);

        assertEquals(50, rows.size());
        for (int index = 0; index < rows.size(); index++) {
            long expectedId = 51L + index;
            assertEquals(expectedId, rows.get(index).entry().id(), "row " + index + " of page 1");
        }
    }

    /**
     * Rule AC-1: the first page is the 50 newest rows; the last page holds what is left.
     * Sends: the same 120 entries; pages 0 and 2, size 50.
     * Expects: page 0 is ids 1 to 50; page 2 is 20 rows, ids 101 to 120.
     */
    @Test
    void merge_firstAndLastPage() {
        Map<String, List<AuditEntry>> byService = spreadOverServices(120);

        List<AuditRow> first = merger.merge(byService, 0, PAGE_SIZE);
        List<AuditRow> last = merger.merge(byService, 2, PAGE_SIZE);

        assertEquals(50, first.size());
        assertEquals(1L, first.get(0).entry().id());
        assertEquals(50L, first.get(49).entry().id());
        assertEquals(20, last.size());
        assertEquals(101L, last.get(0).entry().id());
        assertEquals(120L, last.get(19).entry().id());
    }

    /**
     * Rule (spec.md, AuditLogMerger contract): a page past the end is empty, not an error.
     * Sends: the same 120 entries; page 3, size 50.
     * Expects: an empty list.
     */
    @Test
    void merge_pastTheEnd_isEmpty() {
        Map<String, List<AuditEntry>> byService = spreadOverServices(120);

        List<AuditRow> rows = merger.merge(byService, 3, PAGE_SIZE);

        assertTrue(rows.isEmpty(), "page 3 of 120 rows is empty");
    }

    /**
     * Rule (spec.md, AuditLogMerger contract): no entries at all gives an empty page.
     * Sends: three services with empty lists; page 0.
     * Expects: an empty list.
     */
    @Test
    void merge_noEntries_isEmpty() {
        Map<String, List<AuditEntry>> byService = new LinkedHashMap<>();
        byService.put("Auth", new ArrayList<>());
        byService.put("Catalog", new ArrayList<>());
        byService.put("Subscription", new ArrayList<>());

        List<AuditRow> rows = merger.merge(byService, 0, PAGE_SIZE);

        assertTrue(rows.isEmpty());
    }

    /**
     * Rule AC-3 (idea.md "Behavior"): a row is marked "same request" only when its correlation id
     * is not null and equals the id of the row just above it; null ids never match.
     * Sends: six entries, newest first, with correlation ids null, null, a, a, b, a; page 0.
     * Expects: sameRequestAsPrevious false, false, false, true, false, false.
     */
    @Test
    void merge_marksRowsSharingTheCorrelationIdAbove() {
        Map<String, List<AuditEntry>> byService = new LinkedHashMap<>();
        byService.put("Auth", list(
                entry(1L, NOON.minusSeconds(1), "FIRST", null),
                entry(2L, NOON.minusSeconds(2), "SECOND", null)));
        byService.put("Catalog", list(entry(3L, NOON.minusSeconds(3), "THIRD", "a")));
        byService.put("Subscription", list(
                entry(4L, NOON.minusSeconds(4), "FOURTH", "a"),
                entry(5L, NOON.minusSeconds(5), "FIFTH", "b"),
                entry(6L, NOON.minusSeconds(6), "SIXTH", "a")));

        List<AuditRow> rows = merger.merge(byService, 0, PAGE_SIZE);

        assertEquals(6, rows.size());
        assertFalse(rows.get(0).sameRequestAsPrevious(), "the first row has nothing above it");
        assertFalse(rows.get(1).sameRequestAsPrevious(), "two null ids are not the same request");
        assertFalse(rows.get(2).sameRequestAsPrevious(), "a after null");
        assertTrue(rows.get(3).sameRequestAsPrevious(), "a after a, across services");
        assertFalse(rows.get(4).sameRequestAsPrevious(), "b after a");
        assertFalse(rows.get(5).sameRequestAsPrevious(), "a after b");
    }

    /**
     * Rule AC-3 (spec.md: "set within the slice"): the first row of a page is never marked, even
     * when the last row of the previous page shares its correlation id.
     * Sends: four entries all with correlation id x; page 1, size 2.
     * Expects: two rows; the first false, the second true.
     */
    @Test
    void merge_firstRowOfAPage_isNeverMarked() {
        Map<String, List<AuditEntry>> byService = new LinkedHashMap<>();
        byService.put("Catalog", list(
                entry(1L, NOON.minusSeconds(1), "ONE", "x"),
                entry(2L, NOON.minusSeconds(2), "TWO", "x"),
                entry(3L, NOON.minusSeconds(3), "THREE", "x"),
                entry(4L, NOON.minusSeconds(4), "FOUR", "x")));

        List<AuditRow> rows = merger.merge(byService, 1, 2);

        assertEquals(2, rows.size());
        assertEquals(3L, rows.get(0).entry().id());
        assertFalse(rows.get(0).sameRequestAsPrevious(), "the first row of a page");
        assertTrue(rows.get(1).sameRequestAsPrevious(), "x after x within the page");
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param id            the entry's id in its service
     * @param occurredAt    when it happened
     * @param action        the action name, used to recognise the row
     * @param correlationId the request id, or null
     * @return an audit entry by administrator 1 on game 7, outcome SUCCESS
     */
    private static AuditEntry entry(Long id, Instant occurredAt, String action, String correlationId) {
        return new AuditEntry(id, occurredAt, 1L, "ADMIN", action, "GAME", "7", "SUCCESS", "172.18.0.1",
                correlationId, null, null);
    }

    /** @return a changeable list of the given entries, as Jackson would give the controller */
    private static List<AuditEntry> list(AuditEntry... entries) {
        return new ArrayList<>(List.of(entries));
    }

    /**
     * Makes count entries, id n happening n seconds before noon (so id 1 is the newest), dealt
     * to Auth, Catalog and Subscription in turn. Each service's list is oldest first, so the
     * merger has to sort.
     */
    private static Map<String, List<AuditEntry>> spreadOverServices(int count) {
        List<String> services = List.of("Auth", "Catalog", "Subscription");
        Map<String, List<AuditEntry>> byService = new LinkedHashMap<>();
        for (String service : services) {
            byService.put(service, new ArrayList<>());
        }
        for (int n = count; n >= 1; n--) {
            String service = services.get(n % 3);
            byService.get(service).add(entry((long) n, NOON.minusSeconds(n), "ACTION_" + n, null));
        }
        return byService;
    }

    /** Checks a row's service name and action. */
    private static void assertRow(AuditRow row, String service, String action) {
        assertEquals(service, row.service());
        assertEquals(action, row.entry().action());
    }
}
