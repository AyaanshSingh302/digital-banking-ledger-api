package com.ledgerbank.controller;

import com.ledgerbank.domain.enums.AccountStatus;
import com.ledgerbank.dto.account.AccountResponse;
import com.ledgerbank.dto.account.CreateAccountRequest;
import com.ledgerbank.dto.account.LedgerEntryResponse;
import com.ledgerbank.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Accounts & Statements", description = "Bank account lifecycle and double-entry ledger statements")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    @Operation(summary = "Open a new CHECKING or SAVINGS account")
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        AccountResponse created = accountService.createAccount(
                request, authentication, ClientIpResolver.resolve(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List accounts (customers see only owned accounts; teller/auditor/admin see all non-GL accounts)")
    public ResponseEntity<Page<AccountResponse>> listAccounts(
            @RequestParam(required = false) AccountStatus status,
            Authentication authentication,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(accountService.listAccounts(status, authentication, pageable));
    }

    @GetMapping("/{accountId}")
    @PreAuthorize("@accountSecurity.canViewAccount(#accountId, authentication)")
    @Operation(summary = "Retrieve account balance and metadata")
    public ResponseEntity<AccountResponse> getAccount(@PathVariable UUID accountId) {
        return ResponseEntity.ok(accountService.getAccount(accountId));
    }

    @GetMapping("/{accountId}/ledger")
    @PreAuthorize("@accountSecurity.canViewAccount(#accountId, authentication)")
    @Operation(summary = "Retrieve immutable double-entry ledger entries for an account")
    public ResponseEntity<Page<LedgerEntryResponse>> getAccountLedger(
            @PathVariable UUID accountId,
            @PageableDefault(size = 50) Pageable pageable
    ) {
        return ResponseEntity.ok(accountService.getAccountLedger(accountId, pageable));
    }

    @PostMapping("/{accountId}/freeze")
    @PreAuthorize("hasAnyRole('TELLER', 'ADMIN')")
    @Operation(summary = "Freeze an active account (TELLER or ADMIN only)")
    public ResponseEntity<AccountResponse> freezeAccount(
            @PathVariable UUID accountId,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                accountService.freezeAccount(accountId, authentication, ClientIpResolver.resolve(httpRequest))
        );
    }

    @PostMapping("/{accountId}/unfreeze")
    @PreAuthorize("hasAnyRole('TELLER', 'ADMIN')")
    @Operation(summary = "Unfreeze a frozen account (TELLER or ADMIN only)")
    public ResponseEntity<AccountResponse> unfreezeAccount(
            @PathVariable UUID accountId,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                accountService.unfreezeAccount(accountId, authentication, ClientIpResolver.resolve(httpRequest))
        );
    }

    @PostMapping("/{accountId}/close")
    @PreAuthorize("@accountSecurity.canManageAccount(#accountId, authentication)")
    @Operation(summary = "Close a zero-balance account (Owner, TELLER, or ADMIN)")
    public ResponseEntity<AccountResponse> closeAccount(
            @PathVariable UUID accountId,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                accountService.closeAccount(accountId, authentication, ClientIpResolver.resolve(httpRequest))
        );
    }
}
