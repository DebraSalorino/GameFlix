package com.gameflix.subscription;

import com.gameflix.subscription.dto.AuditEntryResponse;
import com.gameflix.subscription.dto.AuditPageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The only writer of the audit log, and its reader for administrators.
 *
 * <p>Where it sits: a feature's service calls {@link #record} after an audited action (from
 * later runs; nothing calls it yet). {@link AuditController} calls {@link #listPage}. Both go
 * through {@link AuditLogRepository} to {@code audit_log}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 ("AuditService.record(...) is the only writer";
 * before/after never hold a password, hash or token; REQ-ADM-024, REQ-CMP-009, 010).
 */
// @Service: Spring creates one shared instance of this class and injects it where needed.
@Service
public class AuditService {

    // SECURITY: field names that must never be written into the log (any letter case).
    private static final List<String> FORBIDDEN_KEY_PARTS = List.of("password", "hash", "token", "secret");

    private final AuditLogRepository repository;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    /**
     * @param repository writes and reads audit rows
     * @param clock      the time source (fixed in tests)
     * @param jsonMapper Spring Boot's Jackson mapper, used to write before/after as JSON
     */
    public AuditService(AuditLogRepository repository, Clock clock, JsonMapper jsonMapper) {
        this.repository = repository;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Appends one entry to the audit log. The correlation id and source address come from the
     * current request ({@link CorrelationIdFilter}); with no request (a scheduled job) they are null.
     *
     * @param actor        who did it ({@link AuditActor#system()} for a job)
     * @param action       what was done, for example GAME_UPDATED
     * @param resourceType the kind of resource, for example GAME
     * @param resourceId   which one, for example "7", or null
     * @param outcome      SUCCESS or DENIED
     * @param before       the changed fields before the action, or null
     * @param after        the changed fields after the action, or null
     * @throws IllegalArgumentException if before or after has a key naming a password, hash,
     *                                  token or secret (nothing is saved)
     */
    public void record(AuditActor actor, String action, String resourceType, String resourceId,
                       AuditOutcome outcome, Map<String, Object> before, Map<String, Object> after) {
        // SECURITY: refuse secrets before anything is written.
        rejectSensitiveKeys(before);
        rejectSensitiveKeys(after);

        // Read the two values the filter stored on the current request, if there is one.
        String correlationId = null;
        String sourceIp = null;
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) {
            correlationId = (String) request.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
            sourceIp = (String) request.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        }

        AuditLogEntry entry = new AuditLogEntry(clock.instant(), actor.userId(), actor.role(), action,
                resourceType, resourceId, outcome, sourceIp, correlationId, toJson(before), toJson(after));
        repository.save(entry);
    }

    /**
     * One page of the log for administrators, newest first.
     *
     * @param page page number from 0
     * @param size entries per page (1 to 50, checked by the controller)
     * @return the page
     */
    public AuditPageResponse listPage(int page, int size) {
        Page<AuditLogEntry> entries = repository.findAllByOrderByOccurredAtDescIdDesc(PageRequest.of(page, size));
        List<AuditEntryResponse> content = new ArrayList<>();
        for (AuditLogEntry entry : entries.getContent()) {
            content.add(new AuditEntryResponse(entry.getId(), entry.getOccurredAt(), entry.getActorUserId(),
                    entry.getActorRole(), entry.getAction(), entry.getResourceType(), entry.getResourceId(),
                    entry.getOutcome().name(), entry.getSourceIp(), entry.getCorrelationId(),
                    entry.getBeforeJson(), entry.getAfterJson()));
        }
        return new AuditPageResponse(content, page, size, entries.getTotalElements(), entries.getTotalPages());
    }

    /**
     * @param fields the before or after fields, or null
     * @throws IllegalArgumentException if a key names a password, hash, token or secret
     */
    private void rejectSensitiveKeys(Map<String, Object> fields) {
        if (fields == null) {
            return;
        }
        for (String key : fields.keySet()) {
            String lowerKey = key.toLowerCase(Locale.ROOT);
            for (String forbidden : FORBIDDEN_KEY_PARTS) {
                if (lowerKey.contains(forbidden)) {
                    throw new IllegalArgumentException("Audit fields must not contain secrets: " + key);
                }
            }
        }
    }

    /**
     * @param fields the fields to write, or null
     * @return them as a JSON object, or null
     */
    private String toJson(Map<String, Object> fields) {
        if (fields == null) {
            return null;
        }
        return jsonMapper.writeValueAsString(fields);
    }
}
