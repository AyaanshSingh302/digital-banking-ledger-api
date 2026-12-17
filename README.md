# Secure Digital Banking & Ledger API

A production-oriented transactional banking and double-entry ledger REST API built with **Java 20**, **Spring Boot 3.4**, **Spring Security 6 (OAuth2 Resource Server + RS256 JWT)**, **Spring Data JPA / Hibernate**, and **Flyway** (supporting **PostgreSQL 16** in production/Docker and **H2** in PostgreSQL compatibility mode for local development and tests).

---

## Key Architecture & Security Guarantees

### 1. Double-Entry Accounting & Invariant Verification
- Every financial mutation (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER`, `REVERSAL`) creates one immutable `bank_transactions` record and **two balanced, append-only `ledger_entries` rows** (`DEBIT` with `-amount`, `CREDIT` with `+amount`).
- Deposits and withdrawals settle against currency-specific `SYSTEM_GL` clearing accounts (`GL-CLEARING-USD`, `GL-CLEARING-EUR`, `GL-CLEARING-GBP`), seeded via Flyway migration `V2__seed_system_gl.sql`.
- All monetary columns use fixed-point `BigDecimal` (`NUMERIC(19, 4)`), and database `CHECK` constraints enforce `amount > 0`, `source_account_id <> destination_account_id`, and non-negative balances on all customer accounts (`CHECKING`, `SAVINGS`).
- `GET /api/v1/audit/reconcile` (`ROLE_AUDITOR` or `ROLE_ADMIN`) runs live SQL invariants checking that global `SUM(signed_amount) == 0`, zero unbalanced transactions exist, and every account's materialized `balance` matches the sum of its ledger entries.

### 2. Concurrency Control & Deadlock-Free Database Locking
- **Pessimistic Row-Level Write Locking (`SELECT ... FOR UPDATE`)**: `AccountRepository.findByIdForUpdate` acquires `LockModeType.PESSIMISTIC_WRITE` row locks inside `@Transactional(isolation = Isolation.READ_COMMITTED)` before validating balances/statuses and mutating balances.
- **Canonical Lock Ordering**: Multi-account operations (`LedgerTransactionExecutor.lockAccountsInCanonicalOrder`) strictly sort involved account UUIDs in ascending order before acquiring row locks, preventing circular-wait deadlocks during concurrent bidirectional transfers (`A -> B` and `B -> A` simultaneously).
- **Optimistic Locking Defense-in-Depth**: `Account` includes a `@Version` column as an additional stale-write safeguard.

### 3. Idempotent Payment Processing
- All mutating payment endpoints require an `Idempotency-Key` header (scoped per `(actorId, endpoint, idempotencyKey)` with a unique constraint in `idempotency_records`).
- **Two-Phase Slot Claim + Atomic Completion**:
  1. `IdempotencyService` acquires an `IN_PROGRESS` slot in an isolated `REQUIRES_NEW` transaction with a canonical SHA-256 hash of the normalized request payload.
  2. Concurrent duplicate requests with the same key wait outside any DB transaction for the winner to commit and replay the exact stored response (`X-Idempotency-Replayed: true`), or receive `409 Conflict` (`IDEMPOTENCY_IN_PROGRESS`) if the wait window elapses.
  3. Reusing an `Idempotency-Key` with a different request payload is rejected with `422 Unprocessable Entity` (`IDEMPOTENCY_PAYLOAD_MISMATCH`).
  4. Successful ledger commits persist the `COMPLETED` idempotency payload in the same ACID transaction as the balance updates and ledger postings.
  5. Deterministic domain rejections (e.g., `INSUFFICIENT_FUNDS`, `ACCOUNT_FROZEN`) are cached as deterministic `FAILED` responses, while transient failures release the slot so clients can safely retry.

### 4. Spring Security (JWT / OAuth2) & RBAC
- Configured as a stateless **OAuth2 Resource Server** using **RS256** asymmetric RSA-2048 signatures (`JwtKeyManager`, `NimbusJwtEncoder`, `NimbusJwtDecoder`).
- Public OAuth2 discovery endpoints:
  - `GET /.well-known/jwks.json` — Active public RSA JWK Set.
  - `GET /.well-known/oauth-authorization-server` — RFC 8414 metadata.
- Token lifecycle (`POST /api/v1/auth/token`):
  - `password` grant — Issues short-lived RS256 access JWT + opaque 256-bit refresh token (stored hashed with SHA-256).
  - `refresh_token` grant — Implements **refresh token rotation** with family-wide **reuse detection** (replaying a rotated token revokes the entire token family).
  - `client_credentials` grant — Issues service JWTs for clearing integrations.
  - `POST /api/v1/auth/revoke` — Persists the JWT `jti` into `revoked_tokens`, immediately rejected by `RevokedTokenValidator`, and revokes refresh token families.
- **RBAC & Ownership Enforcement**:
  - `ROLE_CUSTOMER`: Open accounts, view/close own accounts and statements, initiate transfers/withdrawals from own accounts.
  - `ROLE_TELLER`: All account views, deposits (`SYSTEM_GL` clearing), freeze/unfreeze accounts, transaction reversals.
  - `ROLE_AUDITOR`: Read-only access to accounts, live ledger reconciliation (`/api/v1/audit/reconcile`), and security/financial audit logs (`/api/v1/audit/logs`).
  - `ROLE_ADMIN`: Full administrative access including user role management and user lock/unlock.

---

## Project Structure

```text
src/main/java/com/ledgerbank/
├── config/           # AppProperties, OpenApiConfig, DataSeeder
├── controller/       # Auth, Account, Payment, Audit, Admin, WellKnown controllers
├── domain/
│   ├── entity/       # User, RefreshToken, RevokedToken, Account, BankTransaction, LedgerEntry, IdempotencyRecord, AuditLog
│   └── enums/        # Role, AccountType, AccountStatus, CurrencyCode, TransactionType, etc.
├── dto/              # Request/response Java records with Jakarta Validation
├── exception/        # Domain exceptions + RFC 7807 GlobalExceptionHandler
├── repository/       # Spring Data JPA repositories + PESSIMISTIC_WRITE & reconciliation queries
├── security/         # JwtKeyManager, JwtService, RevokedTokenValidator, SecurityConfig, AccountSecurityService
└── service/          # AuthService, AccountService, IdempotencyService, LedgerTransactionExecutor, PaymentLedgerService, ReconciliationService, AuditService, AdminService
```

---

## Quick Start

### Option 1: Run Locally with Gradle (H2 PostgreSQL-Compatibility Mode)

Requires **Java 20** (`JAVA_HOME` pointing to JDK 20).

```bash
./gradlew test
./gradlew bootRun
```

When running in the default `dev` profile (`app.seed.enabled=true`), `DataSeeder` creates sample users:
- `admin` / `Admin1234!` (`ROLE_ADMIN`)
- `teller` / `Teller1234!` (`ROLE_TELLER`)
- `auditor` / `Auditor1234!` (`ROLE_AUDITOR`)
- `alice` / `Alice1234!` (`ROLE_CUSTOMER`, `$5,000.00 USD`)
- `bob` / `Bob1234!` (`ROLE_CUSTOMER`, `$2,500.00 USD`)

Swagger UI is available at `http://localhost:8080/swagger-ui.html`.

### Option 2: Run with Docker Compose (PostgreSQL 16)

```bash
cp .env.example .env
docker compose up --build
```

---

## Key API Endpoints

| Method | Path | Access | Notes |
| --- | --- | --- | --- |
| `POST` | `/api/v1/auth/register` | Public | Registers `ROLE_CUSTOMER` |
| `POST` | `/api/v1/auth/token` | Public | `password`, `refresh_token`, `client_credentials` |
| `POST` | `/api/v1/auth/revoke` | Authenticated | Revokes JWT `jti` and optional refresh token |
| `GET` | `/.well-known/jwks.json` | Public | Public RSA JWK Set |
| `POST` | `/api/v1/accounts` | Authenticated | Open `CHECKING` or `SAVINGS` account |
| `GET` | `/api/v1/accounts/{id}` | Owner / Teller / Auditor / Admin | Account balance & metadata |
| `GET` | `/api/v1/accounts/{id}/ledger` | Owner / Teller / Auditor / Admin | Paginated ledger postings |
| `POST` | `/api/v1/accounts/{id}/freeze` | `TELLER`, `ADMIN` | Freeze account |
| `POST` | `/api/v1/accounts/{id}/unfreeze` | `TELLER`, `ADMIN` | Unfreeze account |
| `POST` | `/api/v1/accounts/{id}/close` | Owner / Teller / Admin | Requires zero balance |
| `POST` | `/api/v1/payments/transfers` | Owner / Teller / Admin | Requires `Idempotency-Key` |
| `POST` | `/api/v1/payments/deposits` | `TELLER`, `ADMIN` | Requires `Idempotency-Key` |
| `POST` | `/api/v1/payments/withdrawals` | Owner / Teller / Admin | Requires `Idempotency-Key` |
| `POST` | `/api/v1/payments/transactions/{id}/reverse` | `TELLER`, `ADMIN` | Requires `Idempotency-Key` |
| `GET` | `/api/v1/audit/reconcile` | `AUDITOR`, `ADMIN` | Verifies zero-sum double-entry invariants |
| `GET` | `/api/v1/audit/logs` | `AUDITOR`, `ADMIN` | Immutable audit log |
| `PATCH` | `/api/v1/admin/users/{id}/role` | `ADMIN` | Assign user role |
| `PATCH` | `/api/v1/admin/users/{id}/lock` | `ADMIN` | Lock/unlock user account |
