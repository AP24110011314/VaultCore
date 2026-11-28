package com.vaultcore.wallet.repository;

import com.vaultcore.wallet.model.LedgerEntry;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByAccountId(UUID accountId);

    List<LedgerEntry> findByAccountIdOrderByCreatedAtAscIdAsc(UUID accountId);

    List<LedgerEntry> findByTransactionId(UUID transactionId);

    @Query("SELECT COALESCE(SUM(CASE WHEN le.type = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) FROM LedgerEntry le WHERE le.account.id = :accountId")
    Long sumAmountsByAccountId(@Param("accountId") UUID accountId);

    @Query("""
        SELECT t.id
        FROM Transaction t
        LEFT JOIN t.ledgerEntries le
        GROUP BY t.id
        HAVING COUNT(le.id) <> 2
            OR COALESCE(SUM(CASE WHEN le.type = 'CREDIT' THEN le.amount ELSE -le.amount END), 0) <> 0
    """)
    List<UUID> findInvalidTransactionIds();
}
