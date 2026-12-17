package com.ledgerbank.service;

import com.ledgerbank.domain.entity.AuditLog;
import com.ledgerbank.domain.enums.AuditOutcome;
import com.ledgerbank.repository.AuditLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    /**
     * Persists audit logs in an independent transaction so failed or denied operations
     * remain permanently recorded even when the caller's business transaction rolls back.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            UUID actorId,
            String actorUsername,
            String action,
            String resourceType,
            String resourceId,
            AuditOutcome outcome,
            String details,
            String ipAddress
    ) {
        saveLog(actorId, actorUsername, action, resourceType, resourceId, outcome, details, ipAddress);
    }

    /**
     * Persists audit logs within the active transaction so successful financial operations
     * commit atomically with their audit trail without borrowing a second pool connection.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public void recordInCurrentTx(
            UUID actorId,
            String actorUsername,
            String action,
            String resourceType,
            String resourceId,
            AuditOutcome outcome,
            String details,
            String ipAddress
    ) {
        saveLog(actorId, actorUsername, action, resourceType, resourceId, outcome, details, ipAddress);
    }

    private void saveLog(
            UUID actorId,
            String actorUsername,
            String action,
            String resourceType,
            String resourceId,
            AuditOutcome outcome,
            String details,
            String ipAddress
    ) {
        AuditLog entry = new AuditLog(
                actorId,
                truncate(actorUsername, 64),
                truncate(action, 64),
                truncate(resourceType, 64),
                truncate(resourceId, 255),
                outcome,
                details,
                truncate(ipAddress, 64)
        );
        auditLogRepository.save(entry);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> listLogs(Pageable pageable) {
        return auditLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
}
