package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.dto.response.TransactionResponseDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.exception.InsufficientFundsException;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.condition.EnabledIf;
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

@EnabledIf("com.vaultcore.wallet.support.PostgresTestContainerSupport#isDockerAvailable")
class PostgresConcurrencyIntegrationTest extends AbstractPostgresIntegrationTest {

    private User createTestUser() {
        String email = "pg-concurrent-" + UUID.randomUUID() + "@example.com";
        User user = userRepository.save(new User(null, "PG Concurrent User", email));
        Asset gold = assetRepository.findByCode("GOLD_COINS").orElseThrow();
        accountRepository.save(new Account(null, user, gold, AccountType.USER, 0L));
        return user;
    }

    @Test
    void fiftyConcurrentSpendsAgainst200BalanceAllowExactly20WithoutPoolDeadlock() throws InterruptedException {
        User user = createTestUser();
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP,
                user.getEmail(),
                "GOLD_COINS",
                200L,
                "pg-init-" + UUID.randomUUID()
        ));

        int threadCount = 50; // Larger than Hikari maximum-pool-size=8
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger insufficientFailures = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    transactionService.processTransaction(new TransactionRequestDto(
                            TransactionType.SPEND,
                            user.getEmail(),
                            "GOLD_COINS",
                            10L,
                            "pg-spend-" + UUID.randomUUID()
                    ));
                    successes.incrementAndGet();
                } catch (InsufficientFundsException e) {
                    insufficientFailures.incrementAndGet();
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(15, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(20);
        assertThat(insufficientFailures.get()).isEqualTo(30);
        assertThat(transactionService.getBalance(user.getEmail(), "GOLD_COINS").balance()).isEqualTo(0L);

        assertAllLedgerInvariants();
    }

    @Test
    void fiftyConcurrentTopupsLoseNoUpdates() throws InterruptedException {
        User user = createTestUser();
        int threadCount = 50; // Larger than Hikari maximum-pool-size=8
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successes = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    transactionService.processTransaction(new TransactionRequestDto(
                            TransactionType.TOPUP,
                            user.getEmail(),
                            "GOLD_COINS",
                            10L,
                            "pg-topup-" + UUID.randomUUID()
                    ));
                    successes.incrementAndGet();
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(15, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(50);
        assertThat(transactionService.getBalance(user.getEmail(), "GOLD_COINS").balance()).isEqualTo(500L);

        assertAllLedgerInvariants();
    }

    @Test
    void twentyFiveConcurrentRequestsWithSameKeyExecuteExactlyOnce() throws InterruptedException {
        User user = createTestUser();
        String sharedKey = "pg-shared-" + UUID.randomUUID();
        int threadCount = 25; // Larger than Hikari maximum-pool-size=8
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        List<TransactionResponseDto> responses = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    TransactionResult result = transactionService.processTransaction(new TransactionRequestDto(
                            TransactionType.TOPUP,
                            user.getEmail(),
                            "GOLD_COINS",
                            75L,
                            sharedKey
                    ));
                    responses.add(result.response());
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(15, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(responses).hasSize(25);
        UUID expectedTxId = responses.get(0).transactionId();
        for (TransactionResponseDto resp : responses) {
            assertThat(resp.transactionId()).isEqualTo(expectedTxId);
            assertThat(resp.amount()).isEqualTo(75L);
            assertThat(resp.balanceAfter()).isEqualTo(75L);
        }

        assertThat(transactionRepository.findByIdempotencyKey(sharedKey)).isPresent();
        assertThat(ledgerEntryRepository.findByTransactionId(expectedTxId)).hasSize(2);
        assertThat(transactionService.getBalance(user.getEmail(), "GOLD_COINS").balance()).isEqualTo(75L);

        assertAllLedgerInvariants();
    }

    @Test
    void mixedOperationsAcrossSixUsersWithoutDeadlockOrLockTimeout() throws InterruptedException {
        List<User> users = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            User user = createTestUser();
            users.add(user);
            transactionService.processTransaction(new TransactionRequestDto(
                    TransactionType.TOPUP,
                    user.getEmail(),
                    "GOLD_COINS",
                    200L,
                    "pg-seed-" + i + "-" + UUID.randomUUID()
            ));
        }

        int threadCount = 24; // Larger than Hikari maximum-pool-size=8
        int opsPerThread = 3;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int t = 0; t < threadCount; t++) {
            final int threadIdx = t;
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    for (int op = 0; op < opsPerThread; op++) {
                        int idx = threadIdx * opsPerThread + op;
                        User user = users.get(idx % users.size());
                        TransactionType type = (idx % 3 == 0) ? TransactionType.SPEND :
                                (idx % 3 == 1) ? TransactionType.TOPUP : TransactionType.BONUS;
                        try {
                            transactionService.processTransaction(new TransactionRequestDto(
                                    type,
                                    user.getEmail(),
                                    "GOLD_COINS",
                                    10L,
                                    "pg-mixed-" + idx + "-" + UUID.randomUUID()
                            ));
                        } catch (InsufficientFundsException e) {
                            // expected if user balance drops below 10
                        }
                    }
                } catch (Throwable err) {
                    unexpectedErrors.add(err);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(15, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(45, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertAllLedgerInvariants();
    }
}
