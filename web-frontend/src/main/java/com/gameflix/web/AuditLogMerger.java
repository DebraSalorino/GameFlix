package com.gameflix.web;

import com.gameflix.web.dto.AuditEntry;
import com.gameflix.web.dto.AuditGroup;
import com.gameflix.web.dto.AuditRow;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Puts the three services' audit rows into one list, newest first, and cuts out one page.
 *
 * <p>Where it sits: {@link AdminAuditPageController} gives it what each service answered; it
 * returns the rows the page shows. No calls, no state: easy to test on its own.
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.3 ({@code /admin/audit}; REQ-ADM-024).
 */
// @Component: Spring creates one shared instance and gives it to the controller.
@Component
public class AuditLogMerger {

    /**
     * @param entriesByService service name ("Auth", ...) → its rows
     * @param page             the page wanted, from 0
     * @param pageSize         rows per page
     * @return that page of the merged list, each row marked when it belongs to the same request as
     *         the row above
     */
    public List<AuditRow> merge(Map<String, List<AuditEntry>> entriesByService, int page, int pageSize) {
        // 1. One list with every row, each labelled with its service.
        List<AuditRow> all = new ArrayList<>();
        for (Map.Entry<String, List<AuditEntry>> service : entriesByService.entrySet()) {
            for (AuditEntry entry : service.getValue()) {
                all.add(new AuditRow(service.getKey(), entry, false));
            }
        }

        // 2. Newest first; rows at the same moment by service name, then the higher id first, so
        //    the order never changes between two page views.
        all.sort(Comparator.comparing((AuditRow row) -> row.entry().occurredAt()).reversed()
                .thenComparing(AuditRow::service)
                .thenComparing((AuditRow row) -> row.entry().id(), Comparator.reverseOrder()));

        // 3. The page's slice (empty past the end).
        // long arithmetic: a huge page number gives an empty page, not an overflow (run 22 review).
        int from = (int) Math.min((long) page * pageSize, all.size());
        int to = Math.min(from + pageSize, all.size());

        // 4. Mark rows that share a correlation id with the row just above (on this page).
        List<AuditRow> result = new ArrayList<>();
        String previousId = null;
        for (AuditRow row : all.subList(from, to)) {
            String id = row.entry().correlationId();
            boolean sameRequest = id != null && id.equals(previousId);
            result.add(new AuditRow(row.service(), row.entry(), sameRequest));
            previousId = id;
        }
        return result;
    }

    /**
     * Puts the page's rows into groups for the audit table (run 37): rows next to each other with
     * the same correlation id came from one request and share one heading. A row without a
     * correlation id is a group of its own.
     *
     * <p>static: it only reads its argument and keeps no state, so it needs no instance; the
     * controller calls it as {@code AuditLogMerger.group(rows)}.
     *
     * @param rows the page's rows, in order
     * @return the groups, in the same order
     */
    public static List<AuditGroup> group(List<AuditRow> rows) {
        List<AuditGroup> groups = new ArrayList<>();
        List<AuditRow> current = null;
        String currentId = null;
        for (AuditRow row : rows) {
            String id = row.entry().correlationId();
            // Same request as the group being built: add to it. Otherwise start a new group.
            if (current != null && id != null && id.equals(currentId)) {
                current.add(row);
            } else {
                current = new ArrayList<>();
                current.add(row);
                groups.add(new AuditGroup(id, current));
                currentId = id;
            }
        }
        return groups;
    }
}
