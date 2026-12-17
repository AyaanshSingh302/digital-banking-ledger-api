package com.ledgerbank.controller;

import com.ledgerbank.dto.audit.AuditLogResponse;
import com.ledgerbank.dto.audit.ReconciliationReportResponse;
import com.ledgerbank.service.AuditService;
import com.ledgerbank.service.ReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit")
@PreAuthorize("hasAnyRole('AUDITOR', 'ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Audit & Reconciliation", description = "Double-entry ledger invariant verification and security audit log")
public class AuditController {

    private final ReconciliationService reconciliationService;
    private final AuditService auditService;

    public AuditController(ReconciliationService reconciliationService, AuditService auditService) {
        this.reconciliationService = reconciliationService;
        this.auditService = auditService;
    }

    @GetMapping("/reconcile")
    @Operation(summary = "Verify global zero-sum double-entry invariant and per-account materialized balances")
    public ResponseEntity<ReconciliationReportResponse> reconcile() {
        return ResponseEntity.ok(reconciliationService.reconcile());
    }

    @GetMapping("/logs")
    @Operation(summary = "List immutable security and financial audit trail entries")
    public ResponseEntity<Page<AuditLogResponse>> listAuditLogs(@PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(auditService.listLogs(pageable).map(AuditLogResponse::from));
    }
}
