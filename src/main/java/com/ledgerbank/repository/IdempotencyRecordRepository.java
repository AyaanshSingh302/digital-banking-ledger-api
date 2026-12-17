package com.ledgerbank.repository;

import com.ledgerbank.domain.entity.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, UUID> {

    Optional<IdempotencyRecord> findByActorIdAndEndpointAndIdempotencyKey(
            UUID actorId,
            String endpoint,
            String idempotencyKey
    );

    long deleteByExpiresAtBefore(Instant cutoff);
}
