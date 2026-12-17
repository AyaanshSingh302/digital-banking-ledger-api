package com.ledgerbank.service;

import com.ledgerbank.domain.entity.IdempotencyRecord;
import com.ledgerbank.exception.ResourceNotFoundException;
import com.ledgerbank.repository.IdempotencyRecordRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
public class IdempotencySlotStore {

    private final IdempotencyRecordRepository repository;

    public IdempotencySlotStore(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public IdempotencyRecord createInProgressSlot(
            UUID actorId,
            String endpoint,
            String idempotencyKey,
            String requestHash,
            Instant expiresAt
    ) {
        IdempotencyRecord record = new IdempotencyRecord(actorId, endpoint, idempotencyKey, requestHash, expiresAt);
        return repository.saveAndFlush(record);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<IdempotencyRecord> findExisting(UUID actorId, String endpoint, String idempotencyKey) {
        return repository.findByActorIdAndEndpointAndIdempotencyKey(actorId, endpoint, idempotencyKey);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void markCompletedInCurrentTx(UUID slotId, int responseStatus, String responseBody, UUID transactionId) {
        IdempotencyRecord record = repository.findById(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Idempotency slot disappeared: " + slotId));
        record.markCompleted(responseStatus, responseBody, transactionId);
        repository.save(record);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID slotId, int responseStatus, String responseBody) {
        repository.findById(slotId).ifPresent(record -> {
            record.markFailed(responseStatus, responseBody);
            repository.save(record);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deleteSlot(UUID slotId) {
        repository.deleteById(slotId);
    }
}
