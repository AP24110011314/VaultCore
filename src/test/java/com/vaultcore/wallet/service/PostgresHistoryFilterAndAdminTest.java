package com.vaultcore.wallet.service;

import com.vaultcore.wallet.dto.request.CreateAccountRequestDto;
import com.vaultcore.wallet.dto.request.CreateAssetRequestDto;
import com.vaultcore.wallet.dto.request.CreateUserRequestDto;
import com.vaultcore.wallet.dto.request.TransactionRequestDto;
import com.vaultcore.wallet.enums.TransactionType;
import com.vaultcore.wallet.support.AbstractPostgresIntegrationTest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIf("com.vaultcore.wallet.support.PostgresTestContainerSupport#isDockerAvailable")
class PostgresHistoryFilterAndAdminTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private AdminService adminService;

    @Test
    void filteredHistoryAndAdminProvisioningWorkOnPostgres16() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "pg-admin-" + suffix + "@example.com";
        String assetCode = "PG_GEM_" + suffix.toUpperCase();

        var u1 = adminService.createUser(new CreateUserRequestDto("PG User", email));
        var u2 = adminService.createUser(new CreateUserRequestDto("PG User", email));
        assertThat(u1.created()).isTrue();
        assertThat(u2.created()).isFalse();

        var a1 = adminService.createAsset(new CreateAssetRequestDto("PG Gem", assetCode));
        assertThat(a1.created()).isTrue();

        var acc1 = adminService.createAccount(new CreateAccountRequestDto(email, assetCode));
        assertThat(acc1.created()).isTrue();

        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.TOPUP, email, assetCode, 500L, "pg-top-" + suffix));
        transactionService.processTransaction(new TransactionRequestDto(
                TransactionType.SPEND, email, assetCode, 125L, "pg-sp-" + suffix));

        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        Instant to = Instant.now().plus(1, ChronoUnit.HOURS);

        var filtered = transactionService.getTransactionHistory(
                email, TransactionType.SPEND, assetCode, from, to, 0, 10, true);
        assertThat(filtered).hasSize(1);
        assertThat(filtered.get(0).amount()).isEqualTo(125L);
        assertThat(transactionService.countTransactions(email, TransactionType.SPEND, assetCode, from, to)).isEqualTo(1L);

        assertAllLedgerInvariants();
    }
}
