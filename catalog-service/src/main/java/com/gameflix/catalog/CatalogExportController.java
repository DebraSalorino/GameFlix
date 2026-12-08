package com.gameflix.catalog;

import com.gameflix.catalog.dto.CatalogExportResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/me/export}: the caller's own Catalog data, for the data export.
 *
 * <p>Where it sits: SecurityConfig needs a USER or ADMIN token; then <b>controller</b> →
 * {@link CatalogExportService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6.
 */
// @RestController: the return value is written as JSON.
@RestController
public class CatalogExportController {

    private final CatalogExportService catalogExportService;

    /** @param catalogExportService builds the export */
    public CatalogExportController(CatalogExportService catalogExportService) {
        this.catalogExportService = catalogExportService;
    }

    /**
     * @param user the caller (from the token)
     * @return 200 {@code {"favorites":[...],"playHistory":[...]}}
     */
    // @GetMapping: handles GET. @AuthenticationPrincipal: the CurrentUser built from the token.
    @GetMapping("/api/v1/me/export")
    public CatalogExportResponse export(@AuthenticationPrincipal CurrentUser user) {
        return catalogExportService.exportFor(user);
    }
}
