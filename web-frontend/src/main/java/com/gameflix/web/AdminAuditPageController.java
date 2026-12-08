package com.gameflix.web;

import com.gameflix.web.dto.AuditEntry;
import com.gameflix.web.dto.AuditPage;
import com.gameflix.web.dto.AuditRow;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The administrator's audit page: the audit logs of Auth, Catalog and Subscription in one table,
 * newest first, 50 rows per page, with a filter for one service. Read-only.
 *
 * <p>Where it sits: browser → {@link AdminInterceptor} (administrators only, else the 404 page) →
 * <b>AdminAuditPageController</b> → the three clients' {@code adminAudit} → {@link AuditLogMerger}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.3 ({@code /admin/audit}; REQ-ADM-024).
 */
// @Controller: the method returns a template name.
@Controller
public class AdminAuditPageController {

    // Rows per page, the most each service gives at once (docs/SPEC-R2.md section 3.2).
    private static final int PAGE_SIZE = 50;

    private final AuthClient authClient;
    private final CatalogClient catalogClient;
    private final SubscriptionClient subscriptionClient;
    private final AuditLogMerger auditLogMerger;
    private final TokenCookie tokenCookie;

    /**
     * @param authClient         Auth's audit log
     * @param catalogClient      Catalog's audit log
     * @param subscriptionClient Subscription's audit log
     * @param auditLogMerger     merges and pages the rows
     * @param tokenCookie        reads the sign-in cookie
     */
    public AdminAuditPageController(AuthClient authClient, CatalogClient catalogClient,
                                    SubscriptionClient subscriptionClient, AuditLogMerger auditLogMerger,
                                    TokenCookie tokenCookie) {
        this.authClient = authClient;
        this.catalogClient = catalogClient;
        this.subscriptionClient = subscriptionClient;
        this.auditLogMerger = auditLogMerger;
        this.tokenCookie = tokenCookie;
    }

    /**
     * The audit page.
     *
     * @param service all (default), auth, catalog or subscription; anything else means all
     * @param page    the page, from 0 (a negative value means 0)
     * @param request the browser's request (for the cookie)
     * @param model   the page's data
     * @return {@code admin/audit}
     */
    // @GetMapping: handles GET. @RequestParam(defaultValue): optional query parameters.
    @GetMapping("/admin/audit")
    public String audit(@RequestParam(defaultValue = "all") String service, @RequestParam(defaultValue = "0") int page,
                        HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        int wantedPage = Math.max(page, 0);
        String filter = service;
        if (!List.of("auth", "catalog", "subscription").contains(filter)) {
            filter = "all";
        }

        // Which pages to ask each service for. One service: just the wanted page. All: pages 0 to
        // the wanted one, because the merged page N can hold rows from any of a service's first
        // N + 1 pages (one service may have written every recent row).
        int firstPage = 0;
        if (!filter.equals("all")) {
            firstPage = wantedPage;
        }

        Map<String, List<AuditEntry>> entriesByService = new LinkedHashMap<>();
        List<String> missingServices = new ArrayList<>();
        long totalRows = 0;
        for (String name : List.of("Auth", "Catalog", "Subscription")) {
            if (!filter.equals("all") && !filter.equals(name.toLowerCase())) {
                continue;
            }
            try {
                List<AuditEntry> entries = new ArrayList<>();
                long serviceTotal = 0;
                for (int p = firstPage; p <= wantedPage; p++) {
                    AuditPage answer = fetch(name, token, p);
                    entries.addAll(answer.content());
                    // Each page carries the service's total row count: keep it.
                    serviceTotal = answer.totalElements();
                    // Past the end of this service's log every later page is empty too: stop, so a
                    // huge page number costs one call, not millions (run 22 review).
                    if (answer.content().isEmpty()) {
                        break;
                    }
                }
                // Counted only when every page arrived, so a half-read service adds nothing.
                entriesByService.put(name, entries);
                totalRows += serviceTotal;
            } catch (ResourceAccessException | HttpServerErrorException unreachable) {
                // One service down must not hide the others (idea.md): name it instead. Other
                // errors (a 401, say) still reach ServiceErrorHandler (run 21 review lesson).
                missingServices.add(name);
            }
        }

        // One service: its page is already the right slice. All: merge and cut page N out.
        List<AuditRow> rows;
        if (filter.equals("all")) {
            rows = auditLogMerger.merge(entriesByService, wantedPage, PAGE_SIZE);
        } else {
            rows = auditLogMerger.merge(entriesByService, 0, PAGE_SIZE);
        }

        model.addAttribute("rows", rows);
        // The same rows grouped by request, for the table's row groups (run 37).
        model.addAttribute("groups", AuditLogMerger.group(rows));
        model.addAttribute("service", filter);
        model.addAttribute("page", wantedPage);
        // long arithmetic: a huge page number must not overflow into a negative one.
        model.addAttribute("hasNext", totalRows > ((long) wantedPage + 1) * PAGE_SIZE);
        model.addAttribute("missingServices", missingServices);
        return "admin/audit";
    }

    /**
     * @param service "Auth", "Catalog" or "Subscription"
     * @param token   the administrator's access token
     * @param page    the page
     * @return that service's page
     */
    private AuditPage fetch(String service, String token, int page) {
        if (service.equals("Auth")) {
            return authClient.adminAudit(token, page);
        }
        if (service.equals("Catalog")) {
            return catalogClient.adminAudit(token, page);
        }
        return subscriptionClient.adminAudit(token, page);
    }
}
