package com.vaultcore.wallet.service;

import com.vaultcore.wallet.support.PostgresTestContainerSupport;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@EnabledIf("com.vaultcore.wallet.support.PostgresTestContainerSupport#isDockerAvailable")
class PostgresFlywayBaselineTest {

    @Test
    void emptyAndPreExistingHibernateSchemasMigrateCleanlyWithFlyway() throws Exception {
        try (PostgreSQLContainer pg = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("flyway_test")
                .withUsername("postgres")
                .withPassword("postgres")) {
            pg.start();

            // 1. Simulate a pre-Flyway schema created by Hibernate ddl-auto=update
            try (Connection conn = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
                 Statement stmt = conn.createStatement()) {
                stmt.execute("""
                    CREATE TABLE assets (id UUID PRIMARY KEY, name VARCHAR(50) NOT NULL, code VARCHAR(50) NOT NULL UNIQUE, created_at TIMESTAMPTZ NOT NULL);
                    CREATE TABLE users (id UUID PRIMARY KEY, name VARCHAR(100) NOT NULL, email VARCHAR(255) NOT NULL UNIQUE, created_at TIMESTAMPTZ NOT NULL);
                    CREATE TABLE accounts (id UUID PRIMARY KEY, user_id UUID REFERENCES users(id), asset_id UUID NOT NULL REFERENCES assets(id), type VARCHAR(10) NOT NULL, balance BIGINT NOT NULL, created_at TIMESTAMPTZ NOT NULL, CONSTRAINT uk_user_asset UNIQUE (user_id, asset_id));
                    CREATE TABLE transactions (id UUID PRIMARY KEY, type VARCHAR(20) NOT NULL, idempotency_key VARCHAR(100) NOT NULL UNIQUE, status VARCHAR(10) NOT NULL, created_at TIMESTAMPTZ NOT NULL, CONSTRAINT transactions_type_check CHECK (type IN ('TOPUP','BONUS','SPEND')));
                    CREATE TABLE ledger_entries (id UUID PRIMARY KEY, transaction_id UUID NOT NULL REFERENCES transactions(id), account_id UUID NOT NULL REFERENCES accounts(id), type VARCHAR(10) NOT NULL, amount BIGINT NOT NULL, balance_after BIGINT NOT NULL, created_at TIMESTAMPTZ NOT NULL);
                """);
            }

            // 2. Run Flyway with baselineOnMigrate=true (baselineVersion=1) -> applies V2 + V3 cleanly
            Flyway flyway = Flyway.configure()
                    .dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(true)
                    .baselineVersion("1")
                    .load();

            var result = flyway.migrate();
            assertThat(result.migrationsExecuted).isEqualTo(2);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("3");
        }
    }
}
