package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.ReversalRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.request.TransferRequestDto;
import com.vaultcore.wallet.dto.response.ListTransactionResponseDto;
import com.vaultcore.wallet.dto.response.TransactionDetailResponseDto;
import com.vaultcore.wallet.dto.response.TransactionResponseDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.ConflictException;
import com.vaultcore.wallet.exception.InsufficientFundsException;
import com.vaultcore.wallet.exception.ResourceNotFoundException;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.support.AbstractWalletTestSupport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

abstract class TransferAndReversalTestBase extends AbstractWalletTestSupport {

    protected User createUserWithGold(long initialBalance) {
        String email = "b-user-" + UUID.randomUUID() + "@example.com";
        User user = userRepository.save(new User(null, "B User", email));
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        accountRepository.save(new Account(null, user, gold, AccountType.USER, 0L));
        if (initialBalance > 0) {
            transactionService.processTransaction(new TransactionRequestDto(
                    TransactionType.TOPUP, email, "GOLD_COINS", initialBalance, "init-" + UUID.randomUUID()));
        }
        return user;
    }

    @Test
    void transferMovesFundsReplayReturnsSenderBalanceAndHistoryShowsBothSides() {
        User alice = createUserWithGold(500L);
        User bob = createUserWithGold(100L);
        String key = "txf-" + UUID.randomUUID();

        TransactionResult res = transactionService.processTransfer(new TransferRequestDto(
                alice.getEmail(), bob.getEmail(), "GOLD_COINS", 200L, key));

        assertThat(res.replayed()).isFalse();
        assertThat(res.response().transactionType()).isEqualTo(TransactionType.TRANSFER);
        assertThat(res.response().amount()).isEqualTo(200L);
        assertThat(res.response().balanceAfter()).isEqualTo(300L); // sender balance

        // Subsequent spend by Alice changes Alice's balance
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.SPEND, alice.getEmail(), "GOLD_COINS", 50L, "sp-" + UUID.randomUUID()));
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(250L);
        assertThat(transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance()).isEqualTo(300L);

        // Replay must return sender's historical balanceAfter=300
        TransactionResult replay = transactionService.processTransfer(new TransferRequestDto(
                alice.getEmail(), bob.getEmail(), "GOLD_COINS", 200L, key));
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.response().transactionId()).isEqualTo(res.response().transactionId());
        assertThat(replay.response().balanceAfter()).isEqualTo(300L);

        // History for both users
        List<ListTransactionResponseDto> aliceHistory = transactionService.getTransactionHistory(alice.getEmail());
        ListTransactionResponseDto aliceTransfer = aliceHistory.stream()
                .filter(t -> t.transactionId().equals(res.response().transactionId()))
                .findFirst().orElseThrow();
        assertThat(aliceTransfer.direction()).isEqualTo("SENT");
        assertThat(aliceTransfer.counterpartyEmail()).isEqualTo(bob.getEmail());

        List<ListTransactionResponseDto> bobHistory = transactionService.getTransactionHistory(bob.getEmail());
        ListTransactionResponseDto bobTransfer = bobHistory.stream()
                .filter(t -> t.transactionId().equals(res.response().transactionId()))
                .findFirst().orElseThrow();
        assertThat(bobTransfer.direction()).isEqualTo("RECEIVED");
        assertThat(bobTransfer.counterpartyEmail()).isEqualTo(alice.getEmail());

        assertAllLedgerInvariants();
    }

    @Test
    void transferValidatesSelfTransferAndInsufficientFundsAndMissingAccounts() {
        User alice = createUserWithGold(100L);
        User bob = createUserWithGold(0L);

        assertThatThrownBy(() -> transactionService.processTransfer(new TransferRequestDto(
                alice.getEmail(), alice.getEmail(), "GOLD_COINS", 10L, "self-" + UUID.randomUUID())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sender and receiver must be different");

        assertThatThrownBy(() -> transactionService.processTransfer(new TransferRequestDto(
                alice.getEmail(), bob.getEmail(), "GOLD_COINS", 150L, "over-" + UUID.randomUUID())))
                .isInstanceOf(InsufficientFundsException.class);

        assertThatThrownBy(() -> transactionService.processTransfer(new TransferRequestDto(
                alice.getEmail(), bob.getEmail(), "DIAMONDS", 10L, "noacc-" + UUID.randomUUID())))
                .isInstanceOf(ResourceNotFoundException.class);

        assertAllLedgerInvariants();
    }

    @Test
    void reverseAllTransactionTypesEnforcesRulesAndIdempotency() {
        User alice = createUserWithGold(300L);
        User bob = createUserWithGold(100L);

        // 1. Reverse SPEND (always allowed)
        TransactionResult spend = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.SPEND, alice.getEmail(), "GOLD_COINS", 100L, "rev-sp-" + UUID.randomUUID()));
        TransactionResult revSpend = transactionService.reverseTransaction(
                spend.response().transactionId(), new ReversalRequestDto("rk1-" + UUID.randomUUID(), "Refund"));
        assertThat(revSpend.replayed()).isFalse();
        assertThat(revSpend.response().transactionType()).isEqualTo(TransactionType.REVERSAL);
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(300L);

        // Cannot reverse a reversal
        assertThatThrownBy(() -> transactionService.reverseTransaction(
                revSpend.response().transactionId(), new ReversalRequestDto("rk-r-" + UUID.randomUUID(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot reverse a reversal transaction");

        // Double reversal with new key rejected
        assertThatThrownBy(() -> transactionService.reverseTransaction(
                spend.response().transactionId(), new ReversalRequestDto("rk-dup-" + UUID.randomUUID(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Transaction has already been reversed");

        // 2. Reverse BONUS
        TransactionResult bonus = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.BONUS, alice.getEmail(), "GOLD_COINS", 50L, "rev-bn-" + UUID.randomUUID()));
        String revBonusKey = "rk-bn-" + UUID.randomUUID();
        TransactionResult revBonus = transactionService.reverseTransaction(
                bonus.response().transactionId(), new ReversalRequestDto(revBonusKey, "Promo revoked"));
        assertThat(revBonus.replayed()).isFalse();
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(300L);

        // Replay reversal with same key -> 200 replay
        TransactionResult revBonusReplay = transactionService.reverseTransaction(
                bonus.response().transactionId(), new ReversalRequestDto(revBonusKey, "Promo revoked"));
        assertThat(revBonusReplay.replayed()).isTrue();
        assertThat(revBonusReplay.response().transactionId()).isEqualTo(revBonus.response().transactionId());

        // 3. Reverse TOPUP when user has insufficient balance -> 409 Conflict
        TransactionResult topup = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, bob.getEmail(), "GOLD_COINS", 100L, "rev-tp-" + UUID.randomUUID()));
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.SPEND, bob.getEmail(), "GOLD_COINS", 150L, "bob-sp-" + UUID.randomUUID()));
        assertThatThrownBy(() -> transactionService.reverseTransaction(
                topup.response().transactionId(), new ReversalRequestDto("rk-insuf-" + UUID.randomUUID(), null)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Insufficient balance to reverse transaction");

        // 4. Reverse TRANSFER
        TransactionResult transfer = transactionService.processTransfer(new TransferRequestDto(
                alice.getEmail(), bob.getEmail(), "GOLD_COINS", 100L, "rev-txf-" + UUID.randomUUID()));
        TransactionResult revTransfer = transactionService.reverseTransaction(
                transfer.response().transactionId(), new ReversalRequestDto("rk-txf-" + UUID.randomUUID(), "Dispute"));
        assertThat(revTransfer.replayed()).isFalse();
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(300L);
        assertThat(transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance()).isEqualTo(50L);

        // Detail endpoint verification
        TransactionDetailResponseDto detail = transactionService.getTransactionDetail(transfer.response().transactionId());
        assertThat(detail.reversedByTransactionId()).isEqualTo(revTransfer.response().transactionId());
        assertThat(detail.entries()).hasSize(2);

        TransactionDetailResponseDto revDetail = transactionService.getTransactionDetail(revTransfer.response().transactionId());
        assertThat(revDetail.originalTransactionId()).isEqualTo(transfer.response().transactionId());
        assertThat(revDetail.reversalReason()).isEqualTo("Dispute");

        assertAllLedgerInvariants();
    }

    @Test
    void opposingTransfersInParallelNeverDeadlock() throws InterruptedException {
        User alice = createUserWithGold(1000L);
        User bob = createUserWithGold(1000L);

        int threads = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    String from = (idx % 2 == 0) ? alice.getEmail() : bob.getEmail();
                    String to = (idx % 2 == 0) ? bob.getEmail() : alice.getEmail();
                    transactionService.processTransfer(new TransferRequestDto(
                            from, to, "GOLD_COINS", 10L, "oppose-" + idx + "-" + UUID.randomUUID()));
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(errors).isEmpty();
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(1000L);
        assertThat(transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance()).isEqualTo(1000L);
        assertAllLedgerInvariants();
    }

    @Test
    void parallelTransfersDrainingAccountNeverOverdraftAndSharedKeyRunsOnce() throws InterruptedException {
        User alice = createUserWithGold(200L);
        User bob = createUserWithGold(0L);

        int threads = 30;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    transactionService.processTransfer(new TransferRequestDto(
                            alice.getEmail(), bob.getEmail(), "GOLD_COINS", 10L, "drain-" + UUID.randomUUID()));
                    successes.incrementAndGet();
                } catch (InsufficientFundsException e) {
                    insufficient.incrementAndGet();
                } catch (Throwable t) {
                    unexpected.add(t);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(unexpected).isEmpty();
        assertThat(successes.get()).isEqualTo(20);
        assertThat(insufficient.get()).isEqualTo(10);
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(0L);
        assertThat(transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance()).isEqualTo(200L);

        // Concurrent shared transfer key
        String sharedKey = "shared-txf-" + UUID.randomUUID();
        int replayThreads = 15;
        ExecutorService replayExec = Executors.newFixedThreadPool(replayThreads);
        CountDownLatch rReady = new CountDownLatch(replayThreads);
        CountDownLatch rStart = new CountDownLatch(1);
        CountDownLatch rDone = new CountDownLatch(replayThreads);
        List<TransactionResponseDto> responses = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> rErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < replayThreads; i++) {
            replayExec.submit(() -> {
                rReady.countDown();
                try {
                    rStart.await();
                    responses.add(transactionService.processTransfer(new TransferRequestDto(
                            bob.getEmail(), alice.getEmail(), "GOLD_COINS", 50L, sharedKey)).response());
                } catch (Throwable t) {
                    rErrors.add(t);
                } finally {
                    rDone.countDown();
                }
            });
        }
        assertThat(rReady.await(15, TimeUnit.SECONDS)).isTrue();
        rStart.countDown();
        assertThat(rDone.await(45, TimeUnit.SECONDS)).isTrue();
        replayExec.shutdown();

        assertThat(rErrors).isEmpty();
        assertThat(responses).hasSize(replayThreads);
        UUID txId = responses.get(0).transactionId();
        assertThat(responses).allMatch(r -> r.transactionId().equals(txId) && r.balanceAfter().equals(150L));
        assertThat(transactionService.getBalance(bob.getEmail(), "GOLD_COINS").balance()).isEqualTo(150L);
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(50L);

        assertAllLedgerInvariants();
    }

    @Test
    void concurrentDoubleReversalAllowsAtMostOneReversal() throws InterruptedException {
        User alice = createUserWithGold(500L);
        TransactionResult topup = transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, alice.getEmail(), "GOLD_COINS", 100L, "conc-rev-src-" + UUID.randomUUID()));

        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    transactionService.reverseTransaction(
                            topup.response().transactionId(),
                            new ReversalRequestDto("conc-rk-" + UUID.randomUUID(), "concurrent"));
                    successes.incrementAndGet();
                } catch (ConflictException e) {
                    conflicts.incrementAndGet();
                } catch (Throwable t) {
                    unexpected.add(t);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(unexpected).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(threads - 1);
        assertThat(transactionService.getBalance(alice.getEmail(), "GOLD_COINS").balance()).isEqualTo(500L);
        assertAllLedgerInvariants();
    }
}
