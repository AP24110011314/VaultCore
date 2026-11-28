ALTER TABLE transactions DROP CONSTRAINT transactions_type_check;
ALTER TABLE transactions ADD CONSTRAINT transactions_type_check
    CHECK (type IN ('TOPUP', 'BONUS', 'SPEND', 'TRANSFER', 'REVERSAL'));

ALTER TABLE transactions ADD COLUMN original_transaction_id UUID;
ALTER TABLE transactions ADD COLUMN reversal_reason VARCHAR(255);

ALTER TABLE transactions ADD CONSTRAINT fk_transactions_original
    FOREIGN KEY (original_transaction_id) REFERENCES transactions (id);
ALTER TABLE transactions ADD CONSTRAINT uk_transactions_original_tx
    UNIQUE (original_transaction_id);
