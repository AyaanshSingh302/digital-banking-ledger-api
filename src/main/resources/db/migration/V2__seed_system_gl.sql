-- Seed immutable General Ledger (SYSTEM_GL) clearing accounts per supported currency
-- Used as the counterparty for external deposits and withdrawals so double-entry sum always equals zero.

INSERT INTO accounts (id, account_number, owner_id, account_type, currency, balance, status, version, created_at, updated_at)
VALUES
    ('00000000-0000-0000-0000-000000000001', 'GL-CLEARING-USD', NULL, 'SYSTEM_GL', 'USD', 0.0000, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('00000000-0000-0000-0000-000000000002', 'GL-CLEARING-EUR', NULL, 'SYSTEM_GL', 'EUR', 0.0000, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('00000000-0000-0000-0000-000000000003', 'GL-CLEARING-GBP', NULL, 'SYSTEM_GL', 'GBP', 0.0000, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
