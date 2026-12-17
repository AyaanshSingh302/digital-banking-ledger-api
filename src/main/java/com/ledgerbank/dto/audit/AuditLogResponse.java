package com.ledgerbank.dto.audit;

import com.ledgerbank.domain.entity.AuditLog;
import com.ledgerbank.domain.enums.AuditOutcome;

import java.time.Instant;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        UUID actorId,
        String actorUsername,
        String action,
        String resourceType,
        String resourceId,
        AuditOutcome outcome,
        String details,
        String ipAddress,
        Instant createdAt
) {
    public static AuditLogResponse from(AuditLog log) {
        return new AuditLogResponse(
                log.getId(),
                log.getActorId(),
                log.getActorUsername(),
                log.getAction(),
                log.getResourceType(),
                log.getResourceId(),
                log.getOutcome(),
                log.getDetails(),
                log.getIpAddress(),
                log.getCreatedAt()
        );
    }
}
