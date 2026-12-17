package com.ledgerbank.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerbank.dto.payment.DepositRequest;
import com.ledgerbank.dto.payment.ReversalRequest;
import com.ledgerbank.dto.payment.TransactionResponse;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.dto.payment.WithdrawalRequest;
import com.ledgerbank.service.PaymentLedgerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Payments & Transfers", description = "Idempotent double-entry transfers, deposits, withdrawals, and reversals")
public class PaymentController {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String REPLAYED_HEADER = "X-Idempotency-Replayed";

    private final PaymentLedgerService paymentLedgerService;
    private final ObjectMapper objectMapper;

    public PaymentController(PaymentLedgerService paymentLedgerService, ObjectMapper objectMapper) {
        this.paymentLedgerService = paymentLedgerService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/transfers")
    @Operation(summary = "Execute an idempotent transfer between two accounts with canonical row locking")
    public ResponseEntity<?> transfer(
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransferRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        PaymentLedgerService.IdempotentExecutionResult result = paymentLedgerService.transfer(
                idempotencyKey, request, authentication, ClientIpResolver.resolve(httpRequest)
        );
        return toResponseEntity(result);
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasAnyRole('TELLER', 'ADMIN')")
    @Operation(summary = "Execute an idempotent deposit backed by SYSTEM_GL clearing account (TELLER or ADMIN)")
    public ResponseEntity<?> deposit(
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody DepositRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        PaymentLedgerService.IdempotentExecutionResult result = paymentLedgerService.deposit(
                idempotencyKey, request, authentication, ClientIpResolver.resolve(httpRequest)
        );
        return toResponseEntity(result);
    }

    @PostMapping("/withdrawals")
    @Operation(summary = "Execute an idempotent withdrawal to SYSTEM_GL clearing account")
    public ResponseEntity<?> withdraw(
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        PaymentLedgerService.IdempotentExecutionResult result = paymentLedgerService.withdraw(
                idempotencyKey, request, authentication, ClientIpResolver.resolve(httpRequest)
        );
        return toResponseEntity(result);
    }

    @PostMapping("/transactions/{transactionId}/reverse")
    @PreAuthorize("hasAnyRole('TELLER', 'ADMIN')")
    @Operation(summary = "Reverse a completed transaction via offsetting double-entry ledger entries (TELLER or ADMIN)")
    public ResponseEntity<?> reverse(
            @RequestHeader(IDEMPOTENCY_HEADER) String idempotencyKey,
            @PathVariable UUID transactionId,
            @Valid @RequestBody(required = false) ReversalRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        PaymentLedgerService.IdempotentExecutionResult result = paymentLedgerService.reverse(
                idempotencyKey, transactionId, request, authentication, ClientIpResolver.resolve(httpRequest)
        );
        return toResponseEntity(result);
    }

    @GetMapping("/transactions/{transactionId}")
    @PreAuthorize("@accountSecurity.canViewTransaction(#transactionId, authentication)")
    @Operation(summary = "Get transaction details and double-entry ledger postings")
    public ResponseEntity<TransactionResponse> getTransaction(@PathVariable UUID transactionId) {
        return ResponseEntity.ok(paymentLedgerService.getTransaction(transactionId));
    }

    private ResponseEntity<?> toResponseEntity(PaymentLedgerService.IdempotentExecutionResult result) {
        if (!result.replayed()) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .header(REPLAYED_HEADER, "false")
                    .body(result.body());
        }
        MediaType contentType = result.status() >= 400
                ? MediaType.APPLICATION_PROBLEM_JSON
                : MediaType.APPLICATION_JSON;
        try {
            JsonNode tree = objectMapper.readTree(result.rawReplayedBody());
            return ResponseEntity.status(result.status())
                    .header(REPLAYED_HEADER, "true")
                    .contentType(contentType)
                    .body(tree);
        } catch (JsonProcessingException ex) {
            return ResponseEntity.status(result.status())
                    .header(REPLAYED_HEADER, "true")
                    .contentType(contentType)
                    .body(result.rawReplayedBody());
        }
    }
}
