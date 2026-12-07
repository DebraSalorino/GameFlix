package com.gameflix.subscription.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * The query parameters of {@code GET /api/v1/admin/audit}, for example {@code ?page=0&size=50}.
 *
 * <p>Where it sits: Spring builds it from the query string; {@code @Valid} in
 * {@code AuditController} checks it (failure → 400 "Invalid input").
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 (50 per page) and SPEC.md section 4 (validated records).
 *
 * @param page page number from 0; null means 0
 * @param size entries per page, 1 to 50; null means 50
 */
public record AuditPageParams(
        // @Min / @Max: the number must be in this range. Null (not sent) passes.
        @Min(0)
        Integer page,

        @Min(1)
        @Max(50)
        Integer size) {
}
