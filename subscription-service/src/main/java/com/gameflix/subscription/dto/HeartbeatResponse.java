package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * Answer of a successful heartbeat (docs/SPEC-R2.md section 7.6).
 *
 * @param sessionId  the session
 * @param lastSeenAt the moment it was last seen (now)
 */
public record HeartbeatResponse(Long sessionId, Instant lastSeenAt) {
}
