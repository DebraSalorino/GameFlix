package com.gameflix.subscription;

import com.gameflix.subscription.dto.AuditPageParams;
import com.gameflix.subscription.dto.AuditPageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

/**
 * The administrator's view of this service's audit log: {@code GET /api/v1/admin/audit}.
 *
 * <p>Where it sits: Spring Security has already required role ADMIN for every
 * {@code /api/v1/admin/**} path ({@link SecurityConfig}, rule E-7); then <b>controller</b> →
 * {@link AuditService#listPage} → {@code audit_log}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 ("GET /api/v1/admin/audit?page=&size= in each service:
 * ADMIN only, newest first, 50 per page").
 */
// @RestController: the return value is written as JSON.
@RestController
public class AuditController {

    private final AuditService auditService;

    /** @param auditService reads the log */
    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * One page of the audit log, newest first.
     *
     * @param params page (default 0) and size (default 50, at most 50)
     * @return 200 with the page; 400 for a bad page or size; 401 or 403 from security
     */
    // @Valid @ModelAttribute: build the record from the query parameters and check its rules.
    @GetMapping("/api/v1/admin/audit")
    public AuditPageResponse listAudit(@Valid @ModelAttribute AuditPageParams params) {
        // Parameters that were not sent mean the first page of 50 (docs/SPEC-R2.md section 3.2).
        int page = 0;
        if (params.page() != null) {
            page = params.page();
        }
        int size = 50;
        if (params.size() != null) {
            size = params.size();
        }
        return auditService.listPage(page, size);
    }
}
