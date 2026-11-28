package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.response.ScheduledReconciliationStatusDto;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.repository.AccountRepository;
import com.vaultcore.wallet.repository.LedgerEntryRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationScheduler.class);

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final MeterRegistry meterRegistry;
    private final AtomicReference<ScheduledReconciliationStatusDto> latestResult = new AtomicReference<>();

    public ReconciliationScheduler(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            MeterRegistry meterRegistry) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(
            initialDelayString = "${vaultcore.reconciliation.initial-delay-ms:10000}",
            fixedDelayString = "${vaultcore.reconciliation.fixed-delay-ms:300000}"
    )
    public void scheduledRun() {
        runReconciliationCheck();
    }

    @Transactional(readOnly = true)
    public ScheduledReconciliationStatusDto runReconciliationCheck() {
        long systemTotal = accountRepository.sumAllBalances();
        List<Account> allAccounts = accountRepository.findAll();
        List<UUID> mismatchedAccounts = new ArrayList<>();

        for (Account acc : allAccounts) {
            Long ledgerSum = ledgerEntryRepository.sumAmountsByAccountId(acc.getId());
            long ledgerBalance = ledgerSum != null ? ledgerSum : 0L;
            if (acc.getBalance() != ledgerBalance) {
                mismatchedAccounts.add(acc.getId());
            }
        }

        List<UUID> invalidTransactions = ledgerEntryRepository.findInvalidTransactionIds();
        boolean passed = (systemTotal == 0) && mismatchedAccounts.isEmpty() && invalidTransactions.isEmpty();

        String summary;
        if (passed) {
            summary = String.format("OK (%d accounts verified, systemTotal=0)", allAccounts.size());
            meterRegistry.counter("vaultcore.reconciliation.runs", "status", "ok").increment();
        } else {
            summary = String.format(
                    "MISMATCH (systemTotal=%d, mismatchedAccounts=%s, invalidTransactions=%s)",
                    systemTotal, mismatchedAccounts, invalidTransactions);
            log.error("Scheduled ledger reconciliation failed: {}", summary);
            meterRegistry.counter("vaultcore.reconciliation.runs", "status", "mismatch").increment();
            meterRegistry.counter("vaultcore.reconciliation.mismatches").increment();
        }

        ScheduledReconciliationStatusDto status = new ScheduledReconciliationStatusDto(
                Instant.now().truncatedTo(ChronoUnit.MICROS),
                passed,
                summary,
                List.copyOf(mismatchedAccounts),
                List.copyOf(invalidTransactions)
        );
        latestResult.set(status);
        return status;
    }

    public ScheduledReconciliationStatusDto getLatestResult() {
        return latestResult.get();
    }
}
