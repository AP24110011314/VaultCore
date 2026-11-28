CREATE TABLE assets (
    id UUID PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    code VARCHAR(50) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_assets_code UNIQUE (code)
);

CREATE TABLE users (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_users_email UNIQUE (email)
);

CREATE TABLE accounts (
    id UUID PRIMARY KEY,
    user_id UUID,
    asset_id UUID NOT NULL,
    type VARCHAR(10) NOT NULL,
    balance BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_user_asset UNIQUE (user_id, asset_id),
    CONSTRAINT fk_accounts_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_accounts_asset FOREIGN KEY (asset_id) REFERENCES assets (id),
    CONSTRAINT accounts_type_check CHECK (type IN ('USER', 'SYSTEM'))
);

CREATE UNIQUE INDEX uk_accounts_system_asset ON accounts (asset_id) WHERE type = 'SYSTEM';

CREATE TABLE transactions (
    id UUID PRIMARY KEY,
    type VARCHAR(20) NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    status VARCHAR(10) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_transactions_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT transactions_type_check CHECK (type IN ('TOPUP', 'BONUS', 'SPEND')),
    CONSTRAINT transactions_status_check CHECK (status IN ('SUCCESS', 'FAILED'))
);

CREATE INDEX idx_transactions_created_at ON transactions (created_at);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    transaction_id UUID NOT NULL,
    account_id UUID NOT NULL,
    type VARCHAR(10) NOT NULL,
    amount BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_le_transaction FOREIGN KEY (transaction_id) REFERENCES transactions (id),
    CONSTRAINT fk_le_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT ledger_entries_type_check CHECK (type IN ('CREDIT', 'DEBIT')),
    CONSTRAINT ledger_entries_amount_positive CHECK (amount > 0)
);

CREATE INDEX idx_le_tx ON ledger_entries (transaction_id);
CREATE INDEX idx_le_acc ON ledger_entries (account_id);
