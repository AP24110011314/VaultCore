package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.ReversalRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.dto.response.TransactionResponseDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.LedgerEntryType;
import com.vaultcore.wallet.enums.Status;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.ConflictException;
import com.vaultcore.wallet.exception.InsufficientFundsException;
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
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class TransactionProcessor {

    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final AccountRepository accountRepository;
    private final MeterRegistry meterRegistry;

    public TransactionProcessor(TransactionRepository transactionRepository,
                                LedgerEntryRepository ledgerEntryRepository,
                                UserRepository userRepository,
                                AssetRepository assetRepository,
                                AccountRepository accountRepository) {
        this(transactionRepository, ledgerEntryRepository, userRepository, assetRepository, accountRepository,
                new SimpleMeterRegistry());
    }

    @Autowired
    public TransactionProcessor(TransactionRepository transactionRepository,
                                LedgerEntryRepository ledgerEntryRepository,
                                UserRepository userRepository,
                                AssetRepository assetRepository,
                                AccountRepository accountRepository,
                                MeterRegistry meterRegistry) {
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.userRepository = userRepository;
        this.assetRepository = assetRepository;
        this.accountRepository = accountRepository;
        this.meterRegistry = meterRegistry != null ? meterRegistry : new SimpleMeterRegistry();
    }

    public record IdempotencyExpectation(
            TransactionType type,
            String actorEmail,
            String receiverEmail,
            String assetCode,
            Long amount,
            UUID originalTransactionId
    ) {
        public static IdempotencyExpectation forSingle(TransactionRequestDto req) {
            return new IdempotencyExpectation(req.type(), req.email(), null, req.assetCode(), req.amount(), null);
        }

        public static IdempotencyExpectation forTransfer(TransferRequestDto req) {
            return new IdempotencyExpectation(TransactionType.TRANSFER, req.senderEmail(), req.receiverEmail(), req.assetCode(), req.amount(), null);
        }

        public static IdempotencyExpectation forReversal(UUID originalTxId) {
            return new IdempotencyExpectation(TransactionType.REVERSAL, null, null, null, null, originalTxId);
        }
    }

    @Transactional
    public TransactionResult process(TransactionRequestDto request) {
        IdempotencyExpectation expectation = IdempotencyExpectation.forSingle(request);
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            if (request.type() == TransactionType.TRANSFER || request.type() == TransactionType.REVERSAL) {
                throw new IllegalArgumentException(
                        "Use /api/v1/transfers for TRANSFER or /api/v1/transactions/{id}/reverse for REVERSAL");
            }

            // 1. Fast path: find transaction by idempotencyKey
            Optional<Transaction> existing = transactionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (existing.isPresent()) {
                return replay(existing.get(), expectation);
            }

            // 2. Load user and asset; resolve account IDs only
            User user = userRepository.findByEmailIgnoreCase(request.email())
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));

            Asset asset = assetRepository.findByCode(request.assetCode())
                    .orElseThrow(() -> new ResourceNotFoundException("Asset not found"));

            UUID userAccountId = accountRepository.findIdByUserIdAndAssetId(user.getId(), asset.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

            UUID systemAccountId = accountRepository.findIdByTypeAndAssetId(AccountType.SYSTEM, asset.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("System Account not found"));

            // 3. SELECT ... FOR UPDATE on both accounts, smaller UUID first
            Map<UUID, Account> locked = lockAccountsInOrder(
                    userAccountId, "Account not found",
                    systemAccountId, "System Account not found");
            Account userAccount = locked.get(userAccountId);
            Account systemAccount = locked.get(systemAccountId);

            // 4. Re-check idempotency under lock
            Optional<Transaction> txUnderLock = transactionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (txUnderLock.isPresent()) {
                return replay(txUnderLock.get(), expectation);
            }

            // 5. Debit and credit according to transaction type
            if (request.type() == TransactionType.SPEND) {
                userAccount.debit(request.amount());
                systemAccount.credit(request.amount());
            } else if (request.type() == TransactionType.TOPUP || request.type() == TransactionType.BONUS) {
                systemAccount.debit(request.amount());
                userAccount.credit(request.amount());
            }

            // 6. Insert transaction (flushed immediately) and ledger entries
            Transaction transaction = new Transaction();
            transaction.setType(request.type());
            transaction.setIdempotencyKey(request.idempotencyKey());
            transaction.setStatus(Status.SUCCESS);
            transaction = transactionRepository.saveAndFlush(transaction);

            LedgerEntry userEntry = createLedgerEntry(
                    transaction,
                    userAccount,
                    request.type() == TransactionType.SPEND ? LedgerEntryType.DEBIT : LedgerEntryType.CREDIT,
                    request.amount());

            LedgerEntry systemEntry = createLedgerEntry(
                    transaction,
                    systemAccount,
                    request.type() == TransactionType.SPEND ? LedgerEntryType.CREDIT : LedgerEntryType.DEBIT,
                    request.amount());

            ledgerEntryRepository.saveAll(List.of(userEntry, systemEntry));
            accountRepository.saveAll(List.of(userAccount, systemAccount));

            meterRegistry.counter("vaultcore.transactions.total", "type", transaction.getType().name()).increment();

            TransactionResponseDto response = new TransactionResponseDto(
                    transaction.getId(),
                    transaction.getType(),
                    request.amount(),
                    userAccount.getBalance(),
                    transaction.getStatus(),
                    transaction.getCreatedAt()
            );
            return new TransactionResult(response, false);
        } catch (InsufficientFundsException ex) {
            meterRegistry.counter("vaultcore.transactions.rejections", "reason", "insufficient_funds").increment();
            throw ex;
        } finally {
            sample.stop(meterRegistry.timer("vaultcore.transactions.process.duration"));
        }
    }

    @Transactional
    public TransactionResult transfer(TransferRequestDto request) {
        IdempotencyExpectation expectation = IdempotencyExpectation.forTransfer(request);
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            // 1. Fast path: idempotency check
            Optional<Transaction> existing = transactionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (existing.isPresent()) {
                return replay(existing.get(), expectation);
            }

            if (request.senderEmail().trim().equalsIgnoreCase(request.receiverEmail().trim())) {
                throw new IllegalArgumentException("Sender and receiver must be different");
            }

            // 2. Load sender, receiver, asset, and resolve account IDs only
            User sender = userRepository.findByEmailIgnoreCase(request.senderEmail().trim())
                    .orElseThrow(() -> new ResourceNotFoundException("Sender user not found"));
            User receiver = userRepository.findByEmailIgnoreCase(request.receiverEmail().trim())
                    .orElseThrow(() -> new ResourceNotFoundException("Receiver user not found"));
            Asset asset = assetRepository.findByCode(request.assetCode())
                    .orElseThrow(() -> new ResourceNotFoundException("Asset not found"));

            UUID senderAccountId = accountRepository.findIdByUserIdAndAssetId(sender.getId(), asset.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Sender account not found"));
            UUID receiverAccountId = accountRepository.findIdByUserIdAndAssetId(receiver.getId(), asset.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Receiver account not found"));

            // 3. SELECT ... FOR UPDATE on both user accounts in ascending UUID order
            Map<UUID, Account> locked = lockAccountsInOrder(
                    senderAccountId, "Sender account not found",
                    receiverAccountId, "Receiver account not found");
            Account senderAccount = locked.get(senderAccountId);
            Account receiverAccount = locked.get(receiverAccountId);

            // 4. Re-check idempotency under lock
            Optional<Transaction> txUnderLock = transactionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (txUnderLock.isPresent()) {
                return replay(txUnderLock.get(), expectation);
            }

            // 5. Debit sender, credit receiver
            senderAccount.debit(request.amount());
            receiverAccount.credit(request.amount());

            // 6. Insert transaction and two ledger entries
            Transaction transaction = new Transaction();
            transaction.setType(TransactionType.TRANSFER);
            transaction.setIdempotencyKey(request.idempotencyKey());
            transaction.setStatus(Status.SUCCESS);
            transaction = transactionRepository.saveAndFlush(transaction);

            LedgerEntry debitEntry = createLedgerEntry(transaction, senderAccount, LedgerEntryType.DEBIT, request.amount());
            LedgerEntry creditEntry = createLedgerEntry(transaction, receiverAccount, LedgerEntryType.CREDIT, request.amount());

            ledgerEntryRepository.saveAll(List.of(debitEntry, creditEntry));
            accountRepository.saveAll(List.of(senderAccount, receiverAccount));

            meterRegistry.counter("vaultcore.transactions.total", "type", TransactionType.TRANSFER.name()).increment();

            TransactionResponseDto response = new TransactionResponseDto(
                    transaction.getId(),
                    transaction.getType(),
                    request.amount(),
                    senderAccount.getBalance(),
                    transaction.getStatus(),
                    transaction.getCreatedAt()
            );
            return new TransactionResult(response, false);
        } catch (InsufficientFundsException ex) {
            meterRegistry.counter("vaultcore.transactions.rejections", "reason", "insufficient_funds").increment();
            throw ex;
        } finally {
            sample.stop(meterRegistry.timer("vaultcore.transactions.process.duration"));
        }
    }

    @Transactional
    public TransactionResult reverse(UUID originalTxId, ReversalRequestDto request) {
        IdempotencyExpectation expectation = IdempotencyExpectation.forReversal(originalTxId);
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            // 1. Fast path: idempotency check
            Optional<Transaction> existing = transactionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (existing.isPresent()) {
                return replay(existing.get(), expectation);
            }

            // 2. Validate original transaction rules
            Transaction originalTx = transactionRepository.findById(originalTxId)
                    .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

            if (originalTx.getStatus() != Status.SUCCESS) {
                throw new ConflictException("Only SUCCESS transactions can be reversed");
            }
            if (originalTx.getType() == TransactionType.REVERSAL) {
                throw new ConflictException("Cannot reverse a reversal transaction");
            }
            if (transactionRepository.findByOriginalTransactionId(originalTxId).isPresent()) {
                throw new ConflictException("Transaction has already been reversed");
            }

            List<LedgerEntry> origEntries = ledgerEntryRepository.findByTransactionId(originalTxId);
            LedgerEntry origCreditEntry = origEntries.stream()
                    .filter(e -> e.getType() == LedgerEntryType.CREDIT)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Original transaction missing CREDIT entry"));
            LedgerEntry origDebitEntry = origEntries.stream()
                    .filter(e -> e.getType() == LedgerEntryType.DEBIT)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Original transaction missing DEBIT entry"));

            UUID creditedAccountId = origCreditEntry.getAccount().getId();
            UUID debitedAccountId = origDebitEntry.getAccount().getId();
            long amount = origCreditEntry.getAmount();

            // 3. Lock both accounts in ascending UUID order
            Map<UUID, Account> locked = lockAccountsInOrder(
                    creditedAccountId, "Account not found",
                    debitedAccountId, "Account not found");
            Account accountToDebit = locked.get(creditedAccountId);
            Account accountToCredit = locked.get(debitedAccountId);

            // 4. Re-check idempotency and double-reversal under lock
            Optional<Transaction> txUnderLock = transactionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (txUnderLock.isPresent()) {
                return replay(txUnderLock.get(), expectation);
            }
            if (transactionRepository.findByOriginalTransactionId(originalTxId).isPresent()) {
                throw new ConflictException("Transaction has already been reversed");
            }

            // 5. Apply compensating movement
            try {
                accountToDebit.debit(amount);
            } catch (InsufficientFundsException ex) {
                throw new ConflictException("Insufficient balance to reverse transaction");
            }
            accountToCredit.credit(amount);

            // 6. Insert REVERSAL transaction and opposite ledger entries
            Transaction reversal = new Transaction();
            reversal.setType(TransactionType.REVERSAL);
            reversal.setIdempotencyKey(request.idempotencyKey());
            reversal.setStatus(Status.SUCCESS);
            reversal.setOriginalTransaction(originalTx);
            reversal.setReversalReason(
                    request.reason() != null && !request.reason().isBlank() ? request.reason().trim() : null);
            reversal = transactionRepository.saveAndFlush(reversal);

            LedgerEntry debitEntry = createLedgerEntry(reversal, accountToDebit, LedgerEntryType.DEBIT, amount);
            LedgerEntry creditEntry = createLedgerEntry(reversal, accountToCredit, LedgerEntryType.CREDIT, amount);

            ledgerEntryRepository.saveAll(List.of(debitEntry, creditEntry));
            accountRepository.saveAll(List.of(accountToDebit, accountToCredit));

            meterRegistry.counter("vaultcore.transactions.total", "type", TransactionType.REVERSAL.name()).increment();
            meterRegistry.counter("vaultcore.transactions.reversals").increment();

            LedgerEntry primaryEntry = selectPrimaryEntry(List.of(debitEntry, creditEntry), reversal.getType());
            TransactionResponseDto response = new TransactionResponseDto(
                    reversal.getId(),
                    reversal.getType(),
                    amount,
                    primaryEntry.getBalanceAfter(),
                    reversal.getStatus(),
                    reversal.getCreatedAt()
            );
            return new TransactionResult(response, false);
        } finally {
            sample.stop(meterRegistry.timer("vaultcore.transactions.process.duration"));
        }
    }

    public TransactionResult replay(Transaction transaction) {
        return replay(transaction, null);
    }

    public TransactionResult replay(Transaction transaction, IdempotencyExpectation expectation) {
        List<LedgerEntry> entries = ledgerEntryRepository.findByTransactionId(transaction.getId());
        LedgerEntry primaryEntry = selectPrimaryEntry(entries, transaction.getType());

        if (expectation != null) {
            verifyIdempotencyExpectation(transaction, entries, primaryEntry, expectation);
        }

        meterRegistry.counter("vaultcore.transactions.replays", "type", transaction.getType().name()).increment();

        TransactionResponseDto response = new TransactionResponseDto(
                transaction.getId(),
                transaction.getType(),
                primaryEntry.getAmount(),
                primaryEntry.getBalanceAfter(),
                transaction.getStatus(),
                transaction.getCreatedAt()
        );
        return new TransactionResult(response, true);
    }

    private void verifyIdempotencyExpectation(Transaction transaction,
                                              List<LedgerEntry> entries,
                                              LedgerEntry primaryEntry,
                                              IdempotencyExpectation expectation) {
        if (expectation.type() != null && transaction.getType() != expectation.type()) {
            throw new ConflictException("Idempotency key was already used for a different request");
        }
        if (expectation.originalTransactionId() != null) {
            UUID actualOriginalId = transaction.getOriginalTransaction() != null
                    ? transaction.getOriginalTransaction().getId()
                    : null;
            if (!Objects.equals(actualOriginalId, expectation.originalTransactionId())) {
                throw new ConflictException("Idempotency key was already used for a different request");
            }
        }
        if (expectation.assetCode() != null) {
            String actualAsset = primaryEntry.getAccount() != null && primaryEntry.getAccount().getAsset() != null
                    ? primaryEntry.getAccount().getAsset().getCode()
                    : null;
            if (actualAsset == null || !actualAsset.equalsIgnoreCase(expectation.assetCode().trim())) {
                throw new ConflictException("Idempotency key was already used for a different request");
            }
        }
        if (expectation.amount() != null && Math.abs(primaryEntry.getAmount()) != expectation.amount()) {
            throw new ConflictException("Idempotency key was already used for a different request");
        }
        if (expectation.actorEmail() != null) {
            String actorEmail = null;
            if (transaction.getType() == TransactionType.TRANSFER) {
                actorEmail = entries.stream()
                        .filter(e -> e.getType() == LedgerEntryType.DEBIT && e.getAccount() != null && e.getAccount().getUser() != null)
                        .map(e -> e.getAccount().getUser().getEmail())
                        .findFirst()
                        .orElse(null);
            } else if (primaryEntry.getAccount() != null && primaryEntry.getAccount().getUser() != null) {
                actorEmail = primaryEntry.getAccount().getUser().getEmail();
            }
            if (actorEmail == null || !actorEmail.equalsIgnoreCase(expectation.actorEmail().trim())) {
                throw new ConflictException("Idempotency key was already used for a different request");
            }
        }
        if (expectation.receiverEmail() != null) {
            String receiverEmail = entries.stream()
                    .filter(e -> e.getType() == LedgerEntryType.CREDIT && e.getAccount() != null && e.getAccount().getUser() != null)
                    .map(e -> e.getAccount().getUser().getEmail())
                    .findFirst()
                    .orElse(null);
            if (receiverEmail == null || !receiverEmail.equalsIgnoreCase(expectation.receiverEmail().trim())) {
                throw new ConflictException("Idempotency key was already used for a different request");
            }
        }
    }

    private LedgerEntry selectPrimaryEntry(List<LedgerEntry> entries, TransactionType type) {
        if (type == TransactionType.TRANSFER) {
            return entries.stream()
                    .filter(e -> e.getType() == LedgerEntryType.DEBIT)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Transfer transaction has no DEBIT ledger entry"));
        }
        if (type == TransactionType.REVERSAL) {
            List<LedgerEntry> userEntries = entries.stream()
                    .filter(e -> e.getAccount().getType() == AccountType.USER)
                    .toList();
            if (userEntries.size() == 2) {
                return userEntries.stream()
                        .filter(e -> e.getType() == LedgerEntryType.CREDIT)
                        .findFirst()
                        .orElse(userEntries.get(0));
            }
            if (!userEntries.isEmpty()) {
                return userEntries.get(0);
            }
        }
        return entries.stream()
                .filter(e -> e.getAccount().getType() == AccountType.USER)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Transaction has no user ledger entry"));
    }

    private Map<UUID, Account> lockAccountsInOrder(UUID id1, String missing1Msg, UUID id2, String missing2Msg) {
        if (id1.equals(id2)) {
            Account single = accountRepository.findByIdForUpdate(id1)
                    .orElseThrow(() -> new ResourceNotFoundException(missing1Msg));
            return Map.of(id1, single);
        }
        Account first;
        Account second;
        if (id1.compareTo(id2) < 0) {
            first = accountRepository.findByIdForUpdate(id1)
                    .orElseThrow(() -> new ResourceNotFoundException(missing1Msg));
            second = accountRepository.findByIdForUpdate(id2)
                    .orElseThrow(() -> new ResourceNotFoundException(missing2Msg));
        } else {
            first = accountRepository.findByIdForUpdate(id2)
                    .orElseThrow(() -> new ResourceNotFoundException(missing2Msg));
            second = accountRepository.findByIdForUpdate(id1)
                    .orElseThrow(() -> new ResourceNotFoundException(missing1Msg));
        }
        return Map.of(first.getId(), first, second.getId(), second);
    }

    private LedgerEntry createLedgerEntry(Transaction transaction, Account account, LedgerEntryType type, long amount) {
        LedgerEntry entry = new LedgerEntry();
        entry.setTransaction(transaction);
        entry.setAccount(account);
        entry.setType(type);
        entry.setAmount(amount);
        entry.setBalanceAfter(account.getBalance());
        return entry;
    }
}
