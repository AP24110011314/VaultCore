package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.ReversalRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.dto.response.AccountReconciliationDto;
import com.vaultcore.wallet.dto.response.AssetResponseDto;
import com.vaultcore.wallet.dto.response.AuditReconciliationResponseDto;
import com.vaultcore.wallet.dto.response.BalanceHistoryPointDto;
import com.vaultcore.wallet.dto.response.BalanceResponseDto;
import com.vaultcore.wallet.dto.response.LedgerEntryDetailDto;
import com.vaultcore.wallet.dto.response.ListTransactionResponseDto;
import com.vaultcore.wallet.dto.response.TransactionDetailResponseDto;
import com.vaultcore.wallet.dto.response.TreasuryBalanceDto;
import com.vaultcore.wallet.dto.response.UserAssetBalanceResponseDto;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.LedgerEntryType;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.ConflictException;
import com.vaultcore.wallet.exception.ResourceNotFoundException;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.LedgerEntry;
import com.vaultcore.wallet.model.Transaction;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.AccountRepository;
import com.vaultcore.wallet.repository.AssetRepository;
import com.vaultcore.wallet.repository.LedgerEntryRepository;
import com.vaultcore.wallet.repository.TransactionRepository;
import com.vaultcore.wallet.repository.UserRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {

    private final TransactionProcessor transactionProcessor;
    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final ReconciliationScheduler reconciliationScheduler;

    public TransactionService(TransactionProcessor transactionProcessor,
                              TransactionRepository transactionRepository,
                              UserRepository userRepository,
                              AssetRepository assetRepository,
                              AccountRepository accountRepository,
                              LedgerEntryRepository ledgerEntryRepository,
                              ReconciliationScheduler reconciliationScheduler) {
        this.transactionProcessor = transactionProcessor;
        this.transactionRepository = transactionRepository;
        this.userRepository = userRepository;
        this.assetRepository = assetRepository;
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.reconciliationScheduler = reconciliationScheduler;
    }

    public TransactionResult processTransaction(TransactionRequestDto request) {
        try {
            return transactionProcessor.process(request);
        } catch (DataIntegrityViolationException ex) {
            return replayAfterRace(request.idempotencyKey(), TransactionProcessor.IdempotencyExpectation.forSingle(request), ex);
        }
    }

    public TransactionResult processTransfer(TransferRequestDto request) {
        try {
            return transactionProcessor.transfer(request);
        } catch (DataIntegrityViolationException ex) {
            return replayAfterRace(request.idempotencyKey(), TransactionProcessor.IdempotencyExpectation.forTransfer(request), ex);
        }
    }

    public TransactionResult reverseTransaction(UUID originalTxId, ReversalRequestDto request) {
        try {
            return transactionProcessor.reverse(originalTxId, request);
        } catch (DataIntegrityViolationException ex) {
            return recoverReversalRace(originalTxId, request.idempotencyKey(), ex);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public TransactionResult replayAfterRace(String idempotencyKey, DataIntegrityViolationException originalException) {
        return transactionRepository.findByIdempotencyKey(idempotencyKey)
                .map(transactionProcessor::replay)
                .orElseThrow(() -> originalException);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public TransactionResult replayAfterRace(String idempotencyKey,
                                             TransactionProcessor.IdempotencyExpectation expectation,
                                             DataIntegrityViolationException originalException) {
        return transactionRepository.findByIdempotencyKey(idempotencyKey)
                .map(tx -> transactionProcessor.replay(tx, expectation))
                .orElseThrow(() -> originalException);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public TransactionResult recoverReversalRace(UUID originalTxId, String idempotencyKey, DataIntegrityViolationException originalException) {
        var existingByKey = transactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existingByKey.isPresent()) {
            return transactionProcessor.replay(existingByKey.get(), TransactionProcessor.IdempotencyExpectation.forReversal(originalTxId));
        }
        if (transactionRepository.findByOriginalTransactionId(originalTxId).isPresent()) {
            throw new ConflictException("Transaction has already been reversed");
        }
        throw originalException;
    }

    @Transactional(readOnly = true)
    public BalanceResponseDto getBalance(String email, String assetCode) {
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Asset asset = assetRepository.findByCode(assetCode)
                .orElseThrow(() -> new ResourceNotFoundException("Asset not found"));

        Account account = accountRepository.findByUserIdAndAssetId(user.getId(), asset.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        return new BalanceResponseDto(
                user.getId(),
                user.getEmail(),
                asset.getCode(),
                asset.getName(),
                account.getBalance()
        );
    }

    @Transactional(readOnly = true)
    public List<UserAssetBalanceResponseDto> getBalances(String email) {
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<Asset> allAssets = assetRepository.findAll(Sort.by(Sort.Direction.ASC, "name"));
        List<Account> accounts = accountRepository.findByUserId(user.getId());
        Map<UUID, Long> balanceByAssetId = accounts.stream()
                .collect(Collectors.toMap(a -> a.getAsset().getId(), Account::getBalance, (b1, b2) -> b1));

        return allAssets.stream()
                .map(asset -> new UserAssetBalanceResponseDto(
                        asset.getCode(),
                        asset.getName(),
                        balanceByAssetId.getOrDefault(asset.getId(), 0L)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BalanceHistoryPointDto> getBalanceHistory(String email, String assetCode) {
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Asset asset = assetRepository.findByCode(assetCode.trim().toUpperCase())
                .orElseThrow(() -> new ResourceNotFoundException("Asset not found"));

        return accountRepository.findByUserIdAndAssetId(user.getId(), asset.getId())
                .map(account -> ledgerEntryRepository.findByAccountIdOrderByCreatedAtAscIdAsc(account.getId()).stream()
                        .map(le -> new BalanceHistoryPointDto(
                                le.getTransaction().getId(),
                                le.getTransaction().getType(),
                                le.getAmount(),
                                le.getBalanceAfter(),
                                le.getCreatedAt()
                        ))
                        .toList())
                .orElse(Collections.emptyList());
    }

    @Transactional(readOnly = true)
    public List<AssetResponseDto> getAllAssets() {
        return assetRepository.findAll(Sort.by(Sort.Direction.ASC, "name")).stream()
                .map(a -> new AssetResponseDto(a.getCode(), a.getName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UserResponseDto> getAllUsers() {
        Instant now = Instant.now();
        return userRepository.findAll(Sort.by(Sort.Direction.ASC, "name")).stream()
                .map(u -> new UserResponseDto(
                        u.getId(),
                        u.getName(),
                        u.getEmail(),
                        u.getRole() != null ? u.getRole().name() : "USER",
                        u.isEnabled(),
                        u.getPasswordHash() != null && !u.getPasswordHash().isBlank(),
                        u.isLockedAt(now)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ListTransactionResponseDto> getTransactionHistory(String email) {
        return getTransactionHistory(email, null, null, null, null, 0, 50, false);
    }

    @Transactional(readOnly = true)
    public List<ListTransactionResponseDto> getTransactionHistory(String email, int page, int size) {
        return getTransactionHistory(email, null, null, null, null, page, size, true);
    }

    @Transactional(readOnly = true)
    public List<ListTransactionResponseDto> getTransactionHistory(
            String email,
            TransactionType type,
            String assetCode,
            Instant from,
            Instant to,
            int page,
            int size,
            boolean paginated) {
        boolean hasFilters = type != null
                || (assetCode != null && !assetCode.isBlank())
                || from != null
                || to != null;

        List<Transaction> transactions;
        if (!hasFilters && !paginated) {
            transactions = transactionRepository.findByUserEmail(email);
        } else if (!hasFilters) {
            int sanitizedPage = Math.max(0, page);
            int sanitizedSize = Math.min(100, Math.max(1, size));
            transactions = transactionRepository.findByUserEmail(email, PageRequest.of(sanitizedPage, sanitizedSize));
        } else {
            Specification<Transaction> spec = buildHistorySpec(email, type, assetCode, from, to);
            Sort sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            if (paginated) {
                int sanitizedPage = Math.max(0, page);
                int sanitizedSize = Math.min(100, Math.max(1, size));
                transactions = transactionRepository.findAll(spec, PageRequest.of(sanitizedPage, sanitizedSize, sort))
                        .getContent();
            } else {
                transactions = transactionRepository.findAll(spec, sort);
            }
        }

        if (transactions.isEmpty()) {
            return Collections.emptyList();
        }

        List<UUID> txIds = transactions.stream().map(Transaction::getId).toList();
        Map<UUID, UUID> reversalByOriginalId = transactionRepository.findByOriginalTransactionIdIn(txIds).stream()
                .filter(rev -> rev.getOriginalTransaction() != null)
                .collect(Collectors.toMap(
                        rev -> rev.getOriginalTransaction().getId(),
                        Transaction::getId,
                        (a, b) -> a));

        return transactions.stream()
                .map(t -> toListDto(t, email, reversalByOriginalId.get(t.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public long countTransactions(String email) {
        return transactionRepository.countByUserEmail(email);
    }

    @Transactional(readOnly = true)
    public long countTransactions(String email, TransactionType type, String assetCode, Instant from, Instant to) {
        boolean hasFilters = type != null
                || (assetCode != null && !assetCode.isBlank())
                || from != null
                || to != null;
        if (!hasFilters) {
            return transactionRepository.countByUserEmail(email);
        }
        return transactionRepository.count(buildHistorySpec(email, type, assetCode, from, to));
    }

    @Transactional(readOnly = true)
    public void writeTransactionsCsv(
            String email,
            TransactionType type,
            String assetCode,
            Instant from,
            Instant to,
            Writer writer) throws IOException {
        writer.write("Transaction ID,Type,Asset,Amount,Direction,Counterparty,Status,Original Transaction ID,Created At\n");

        int page = 0;
        int batchSize = 100;
        while (true) {
            List<ListTransactionResponseDto> batch = getTransactionHistory(
                    email, type, assetCode, from, to, page, batchSize, true);
            if (batch.isEmpty()) {
                break;
            }
            for (ListTransactionResponseDto tx : batch) {
                writer.write(csvCell(tx.transactionId()));
                writer.write(',');
                writer.write(csvCell(tx.transactionType()));
                writer.write(',');
                writer.write(csvCell(tx.assetCode()));
                writer.write(',');
                writer.write(csvCell(tx.amount()));
                writer.write(',');
                writer.write(csvCell(tx.direction()));
                writer.write(',');
                writer.write(csvCell(tx.counterpartyEmail()));
                writer.write(',');
                writer.write(csvCell(tx.status()));
                writer.write(',');
                writer.write(csvCell(tx.originalTransactionId()));
                writer.write(',');
                writer.write(csvCell(tx.createdAt()));
                writer.write('\n');
            }
            if (batch.size() < batchSize) {
                break;
            }
            page++;
        }
        writer.flush();
    }

    public Instant parseFromDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(trimmed).atStartOfDay(ZoneOffset.UTC).toInstant();
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException(
                        "Invalid 'from' date format; expected YYYY-MM-DD or ISO-8601 timestamp");
            }
        }
    }

    public Instant parseToDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(trimmed).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().minusNanos(1);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException(
                        "Invalid 'to' date format; expected YYYY-MM-DD or ISO-8601 timestamp");
            }
        }
    }

    private Specification<Transaction> buildHistorySpec(
            String email, TransactionType type, String assetCode, Instant from, Instant to) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            Subquery<UUID> entrySubquery = query.subquery(UUID.class);
            Root<LedgerEntry> le = entrySubquery.from(LedgerEntry.class);
            entrySubquery.select(le.get("id"));
            List<Predicate> subPreds = new ArrayList<>();
            subPreds.add(cb.equal(le.get("transaction"), root));
            subPreds.add(cb.equal(cb.lower(le.get("account").get("user").get("email")), email.toLowerCase()));
            if (assetCode != null && !assetCode.isBlank()) {
                subPreds.add(cb.equal(cb.upper(le.get("account").get("asset").get("code")),
                        assetCode.trim().toUpperCase()));
            }
            entrySubquery.where(subPreds.toArray(new Predicate[0]));
            predicates.add(cb.exists(entrySubquery));

            if (type != null) {
                predicates.add(cb.equal(root.get("type"), type));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private String csvCell(Object value) {
        if (value == null) {
            return "";
        }
        String str = String.valueOf(value);
        if (!str.isEmpty()) {
            char first = str.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                str = "'" + str;
            }
        }
        boolean needsQuotes = str.contains(",") || str.contains("\"") || str.contains("\n") || str.contains("\r");
        if (needsQuotes) {
            return "\"" + str.replace("\"", "\"\"") + "\"";
        }
        return str;
    }

    private ListTransactionResponseDto toListDto(Transaction t, String email, UUID reversedByTxId) {
        LedgerEntry userEntry = t.getLedgerEntries().stream()
                .filter(le -> le.getAccount() != null && le.getAccount().getUser() != null
                        && email.equalsIgnoreCase(le.getAccount().getUser().getEmail()))
                .findFirst()
                .orElse(null);

        LedgerEntry counterpartyEntry = userEntry != null
                ? t.getLedgerEntries().stream()
                        .filter(le -> !le.getId().equals(userEntry.getId()))
                        .findFirst()
                        .orElse(null)
                : null;

        Long amount = null;
        String assetCode = null;
        String direction = null;
        String counterpartyEmail = null;
        Long balanceAfter = null;

        if (userEntry != null) {
            amount = userEntry.getAmount();
            balanceAfter = userEntry.getBalanceAfter();
            if (userEntry.getAccount().getAsset() != null) {
                assetCode = userEntry.getAccount().getAsset().getCode();
            }
            if (t.getType() == TransactionType.TRANSFER) {
                direction = (userEntry.getType() == LedgerEntryType.DEBIT) ? "SENT" : "RECEIVED";
            } else {
                direction = userEntry.getType().name();
            }
            if (counterpartyEntry != null && counterpartyEntry.getAccount() != null) {
                counterpartyEmail = counterpartyEntry.getAccount().getUser() != null
                        ? counterpartyEntry.getAccount().getUser().getEmail()
                        : "Treasury";
            }
        } else if (!t.getLedgerEntries().isEmpty()) {
            LedgerEntry first = t.getLedgerEntries().iterator().next();
            amount = first.getAmount();
            balanceAfter = first.getBalanceAfter();
            if (first.getAccount() != null && first.getAccount().getAsset() != null) {
                assetCode = first.getAccount().getAsset().getCode();
            }
        }

        UUID originalTxId = t.getOriginalTransaction() != null ? t.getOriginalTransaction().getId() : null;

        return new ListTransactionResponseDto(
                t.getId(),
                t.getType(),
                amount,
                assetCode,
                t.getStatus(),
                t.getCreatedAt(),
                direction,
                counterpartyEmail,
                reversedByTxId,
                originalTxId,
                balanceAfter
        );
    }

    @Transactional(readOnly = true)
    public TransactionDetailResponseDto getTransactionDetail(UUID transactionId) {
        Transaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

        List<LedgerEntry> rawEntries = ledgerEntryRepository.findByTransactionId(transactionId).stream()
                .sorted(Comparator.comparing(e -> e.getType().name()))
                .toList();

        String assetCode = null;
        String assetName = null;
        Long amount = null;
        if (!rawEntries.isEmpty()) {
            LedgerEntry first = rawEntries.get(0);
            amount = first.getAmount();
            if (first.getAccount() != null && first.getAccount().getAsset() != null) {
                assetCode = first.getAccount().getAsset().getCode();
                assetName = first.getAccount().getAsset().getName();
            }
        }

        List<LedgerEntryDetailDto> entryDtos = rawEntries.stream()
                .map(le -> {
                    Account acc = le.getAccount();
                    String owner = (acc.getUser() != null) ? acc.getUser().getEmail() : "Treasury";
                    return new LedgerEntryDetailDto(
                            le.getId(),
                            acc.getId(),
                            acc.getType(),
                            owner,
                            le.getType(),
                            le.getAmount(),
                            le.getBalanceAfter(),
                            le.getCreatedAt()
                    );
                })
                .toList();

        UUID originalTxId = tx.getOriginalTransaction() != null ? tx.getOriginalTransaction().getId() : null;
        UUID reversedById = transactionRepository.findByOriginalTransactionId(transactionId)
                .map(Transaction::getId)
                .orElse(null);

        return new TransactionDetailResponseDto(
                tx.getId(),
                tx.getType(),
                tx.getStatus(),
                tx.getIdempotencyKey(),
                tx.getCreatedAt(),
                assetCode,
                assetName,
                amount,
                originalTxId,
                reversedById,
                tx.getReversalReason(),
                entryDtos
        );
    }

    @Transactional(readOnly = true)
    public AuditReconciliationResponseDto getReconciliationAudit() {
        long systemTotal = accountRepository.sumAllBalances();
        boolean systemBalancesToZero = (systemTotal == 0);

        List<Account> allAccounts = accountRepository.findAll();
        List<AccountReconciliationDto> accountResults = new ArrayList<>();
        boolean allAccountsMatch = true;

        for (Account acc : allAccounts) {
            Long ledgerSum = ledgerEntryRepository.sumAmountsByAccountId(acc.getId());
            long ledgerBalance = ledgerSum != null ? ledgerSum : 0L;
            boolean matches = (acc.getBalance() == ledgerBalance);
            if (!matches) {
                allAccountsMatch = false;
            }

            String owner = (acc.getUser() != null) ? acc.getUser().getEmail() : "Treasury";
            String assetCode = (acc.getAsset() != null) ? acc.getAsset().getCode() : "";
            String assetName = (acc.getAsset() != null) ? acc.getAsset().getName() : "";

            accountResults.add(new AccountReconciliationDto(
                    acc.getId(),
                    acc.getType(),
                    owner,
                    assetCode,
                    assetName,
                    acc.getBalance(),
                    ledgerBalance,
                    matches
            ));
        }

        List<TreasuryBalanceDto> treasuryBalances = allAccounts.stream()
                .filter(a -> a.getType() == AccountType.SYSTEM)
                .map(a -> new TreasuryBalanceDto(
                        a.getAsset().getCode(),
                        a.getAsset().getName(),
                        a.getBalance()
                ))
                .toList();

        boolean overallReconciled = systemBalancesToZero && allAccountsMatch;

        return new AuditReconciliationResponseDto(
                systemTotal,
                systemBalancesToZero,
                treasuryBalances,
                accountResults,
                overallReconciled,
                reconciliationScheduler != null ? reconciliationScheduler.getLatestResult() : null
        );
    }

    @Transactional(readOnly = true)
    public boolean isUserPartyToTransaction(UUID transactionId, String email) {
        if (transactionId == null || email == null || email.isBlank()) {
            return false;
        }
        String normalized = email.trim();
        return ledgerEntryRepository.findByTransactionId(transactionId).stream()
                .anyMatch(e -> e.getAccount() != null
                        && e.getAccount().getType() == AccountType.USER
                        && e.getAccount().getUser() != null
                        && e.getAccount().getUser().getEmail() != null
                        && e.getAccount().getUser().getEmail().equalsIgnoreCase(normalized));
    }

    @Transactional(readOnly = true)
    public String lookupEnabledReceiverDisplayName(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        User user = userRepository.findByEmailIgnoreCase(email.trim())
                .filter(User::isEnabled)
                .orElseThrow(() -> new ResourceNotFoundException("Recipient not found"));
        return user.getName();
    }
}
