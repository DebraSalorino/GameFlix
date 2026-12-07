package com.gameflix.subscription;

/**
 * Who performed an audited action: a user (id and role from the token) or the system itself.
 *
 * <p>Where it sits: the first argument of {@link AuditService#record}; its two values become
 * {@code audit_log.actor_user_id} and {@code audit_log.actor_role}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 ("sub and role from the token; null actor for a
 * scheduled job, role SYSTEM").
 *
 * @param userId the user's id (the token's {@code sub}), or null for the system
 * @param role   "USER", "ADMIN", "SERVICE" or "SYSTEM"
 */
public record AuditActor(Long userId, String role) {

    /**
     * The actor for work no user started, such as a scheduled job.
     *
     * @return an actor with no user id and role SYSTEM
     */
    public static AuditActor system() {
        return new AuditActor(null, "SYSTEM");
    }
}
