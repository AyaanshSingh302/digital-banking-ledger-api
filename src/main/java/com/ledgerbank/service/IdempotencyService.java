package com.ledgerbank.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerbank.config.AppProperties;
import com.ledgerbank.domain.entity.IdempotencyRecord;
import com.ledgerbank.domain.enums.IdempotencyStatus;
import com.ledgerbank.exception.BankingException;
import com.ledgerbank.exception.IdempotencyConflictException;
import com.ledgerbank.exception.IdempotencyInProgressException;
import com.ledgerbank.exception.MissingIdempotencyKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class IdempotencyService {

    private final IdempotencySlotStore slotStore;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public IdempotencyService(
            IdempotencySlotStore slotStore,
            AppProperties appProperties,
            ObjectMapper objectMapper
    ) {
        this.slotStore = slotStore;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    public ClaimResult acquireOrReplay(
            UUID actorId,
            String endpoint,
            String rawIdempotencyKey,
            String canonicalPayload
    ) {
        if (rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException("Header 'Idempotency-Key' is required for payment mutations");
        }
        String key = rawIdempotencyKey.trim();
        if (key.length() > 128) {
            throw new MissingIdempotencyKeyException("Header 'Idempotency-Key' must not exceed 128 characters");
        }
        String requestHash = sha256Hex(canonicalPayload);
        Instant expiresAt = Instant.now().plus(appProperties.getIdempotency().getTtlHours(), ChronoUnit.HOURS);

        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                IdempotencyRecord created = slotStore.createInProgressSlot(actorId, endpoint, key, requestHash, expiresAt);
                return ClaimResult.acquired(created.getId());
            } catch (DataIntegrityViolationException ex) {
                Optional<IdempotencyRecord> existingOpt = slotStore.findExisting(actorId, endpoint, key);
                if (existingOpt.isEmpty()) {
                    continue;
                }
                IdempotencyRecord existing = existingOpt.get();
                if (isExpiredOrStale(existing)) {
                    slotStore.deleteSlot(existing.getId());
                    continue;
                }
                if (!existing.getRequestHash().equals(requestHash)) {
                    throw new IdempotencyConflictException(
                            "Idempotency-Key '" + key + "' was already used with a different request payload"
                    );
                }
                if (existing.getStatus() != IdempotencyStatus.IN_PROGRESS) {
                    return ClaimResult.replayed(existing.getResponseStatus(), existing.getResponseBody());
                }
                Optional<ClaimResult> awaited = awaitCompletion(actorId, endpoint, key, requestHash);
                if (awaited.isPresent()) {
                    return awaited.get();
                }
                // Slot was released due to a transient failure; retry acquisition once if allowed
                if (attempt == 0 && slotStore.findExisting(actorId, endpoint, key).isEmpty()) {
                    continue;
                }
                throw new IdempotencyInProgressException(
                        "A request with Idempotency-Key '" + key + "' is currently in progress"
                );
            }
        }
        throw new IdempotencyInProgressException("Could not acquire idempotency lock for key '" + key + "'");
    }

    public void recordDeterministicFailure(UUID slotId, BankingException ex, String endpoint) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setType(URI.create("https://api.ledgerbank.local/errors/" + ex.getErrorCode().toLowerCase()));
        problem.setTitle(ex.getStatus().getReasonPhrase());
        problem.setInstance(URI.create(endpoint));
        problem.setProperty("errorCode", ex.getErrorCode());
        problem.setProperty("timestamp", Instant.now().toString());
        try {
            String json = objectMapper.writeValueAsString(problem);
            slotStore.markFailed(slotId, ex.getStatus().value(), json);
        } catch (JsonProcessingException serializationEx) {
            slotStore.deleteSlot(slotId);
        }
    }

    public void releaseSlot(UUID slotId) {
        slotStore.deleteSlot(slotId);
    }

    private Optional<ClaimResult> awaitCompletion(
            UUID actorId,
            String endpoint,
            String key,
            String requestHash
    ) {
        long deadline = System.currentTimeMillis() + appProperties.getIdempotency().getInProgressWaitMs();
        long interval = Math.max(10L, appProperties.getIdempotency().getInProgressPollIntervalMs());

        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(interval);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
            Optional<IdempotencyRecord> currentOpt = slotStore.findExisting(actorId, endpoint, key);
            if (currentOpt.isEmpty()) {
                return Optional.empty();
            }
            IdempotencyRecord current = currentOpt.get();
            if (!current.getRequestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(
                        "Idempotency-Key '" + key + "' was already used with a different request payload"
                );
            }
            if (current.getStatus() != IdempotencyStatus.IN_PROGRESS) {
                return Optional.of(ClaimResult.replayed(current.getResponseStatus(), current.getResponseBody()));
            }
        }
        return Optional.empty();
    }

    private boolean isExpiredOrStale(IdempotencyRecord record) {
        Instant now = Instant.now();
        if (record.getExpiresAt().isBefore(now)) {
            return true;
        }
        if (record.getStatus() == IdempotencyStatus.IN_PROGRESS) {
            Instant staleCutoff = now.minusSeconds(appProperties.getIdempotency().getStaleInProgressSeconds());
            return record.getUpdatedAt().isBefore(staleCutoff);
        }
        return false;
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record ClaimResult(boolean replayed, UUID slotId, Integer replayedStatus, String replayedBody) {
        public static ClaimResult acquired(UUID slotId) {
            return new ClaimResult(false, slotId, null, null);
        }

        public static ClaimResult replayed(Integer status, String body) {
            return new ClaimResult(true, null, status, body);
        }
    }
}
