package com.gameflix.web;

import com.gameflix.web.dto.AuditEntry;
import com.gameflix.web.dto.AuditGroup;
import com.gameflix.web.dto.AuditRow;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grouping of one page of audit rows by request (run 37-admin-and-polish, spec.md AC-4 and
 * the contract row "Audit /admin/audit": {@code AuditLogMerger.group(rows)} returns
 * {@code List<AuditGroup>}, consecutive rows with the same correlation id, a row without one is
 * its own group; idea.md "Behavior" (audit viewer)).
 *
 * <p>Where it sits: {@link AdminAuditPageController} gives the page's rows (already merged by
 * {@link AuditLogMerger#merge}) to {@code group}, and the template shows one {@code tbody} per
 * group. Here the rows are made by hand. No Spring, no server.
 */
class AuditLogMergerGroupTest {

    /** The latest moment any test row has; older rows are this minus some seconds. */
    private static final Instant NOON = Instant.parse("2026-12-07T12:00:00Z");

    private final AuditLogMerger merger = new AuditLogMerger();

    /**
     * Rule AC-4 (spec.md: "consecutive rows with the same correlation id"): two rows in a row with
     * the same id are one group.
     * Sends: rows FIRST (id "corr-1") and SECOND (id "corr-1", marked same request).
     * Expects: one group, correlation id "corr-1", holding both rows in their order.
     */
    @Test
    void group_twoRowsSameId_isOneGroupOfTwo() {
        AuditRow first = row(1L, 1, "FIRST", "corr-1", false);
        AuditRow second = row(2L, 2, "SECOND", "corr-1", true);

        List<AuditGroup> groups = merger.group(list(first, second));

        assertEquals(1, groups.size(), "one request, one group");
        assertEquals("corr-1", groups.get(0).correlationId());
        assertEquals(2, groups.get(0).rows().size());
        assertSame(first, groups.get(0).rows().get(0), "the newer row first");
        assertSame(second, groups.get(0).rows().get(1), "the older row second");
    }

    /**
     * Rule AC-4 (spec.md: groups are consecutive rows): different ids make separate groups, and
     * an id that comes back after another one starts a new group.
     * Sends: rows with ids a, b, a.
     * Expects: three groups of one row each, with ids a, b, a.
     */
    @Test
    void group_differentIds_areSeparateGroups() {
        List<AuditRow> rows = list(
                row(1L, 1, "ONE", "a", false),
                row(2L, 2, "TWO", "b", false),
                row(3L, 3, "THREE", "a", false));

        List<AuditGroup> groups = merger.group(rows);

        assertEquals(3, groups.size(), "a, b, a is three groups");
        assertEquals("a", groups.get(0).correlationId());
        assertEquals("b", groups.get(1).correlationId());
        assertEquals("a", groups.get(2).correlationId());
        for (AuditGroup group : groups) {
            assertEquals(1, group.rows().size(), "one row per group");
        }
        assertEquals("THREE", groups.get(2).rows().get(0).entry().action());
    }

    /**
     * Rule AC-4 (spec.md: "a row without one is its own group"): rows without a correlation id
     * are never grouped together.
     * Sends: two rows in a row, both with a null correlation id.
     * Expects: two groups of one row each, each with a null correlation id.
     */
    @Test
    void group_nullIds_areEachTheirOwnGroup() {
        AuditRow first = row(1L, 1, "FIRST", null, false);
        AuditRow second = row(2L, 2, "SECOND", null, false);

        List<AuditGroup> groups = merger.group(list(first, second));

        assertEquals(2, groups.size(), "two rows without an id are two groups");
        assertNull(groups.get(0).correlationId());
        assertNull(groups.get(1).correlationId());
        assertSame(first, groups.get(0).rows().get(0));
        assertSame(second, groups.get(1).rows().get(0));
    }

    /**
     * Rule (spec.md contract): an empty page has no groups.
     * Sends: an empty list.
     * Expects: an empty list, not null.
     */
    @Test
    void group_noRows_isEmpty() {
        List<AuditGroup> groups = merger.group(new ArrayList<>());

        assertTrue(groups.isEmpty());
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param id            the entry's id in its service
     * @param secondsBefore how many seconds before noon it happened
     * @param action        the action name, used to recognise the row
     * @param correlationId the request id, or null
     * @param sameRequest   the merge's "same request as the row above" mark
     * @return a Catalog audit row by administrator 1 on game 7, outcome SUCCESS
     */
    private static AuditRow row(Long id, int secondsBefore, String action, String correlationId,
                                boolean sameRequest) {
        AuditEntry entry = new AuditEntry(id, NOON.minusSeconds(secondsBefore), 1L, "ADMIN", action, "GAME", "7",
                "SUCCESS", "172.18.0.1", correlationId, null, null);
        return new AuditRow("Catalog", entry, sameRequest);
    }

    /** @return a changeable list of the given rows */
    private static List<AuditRow> list(AuditRow... rows) {
        return new ArrayList<>(List.of(rows));
    }
}
