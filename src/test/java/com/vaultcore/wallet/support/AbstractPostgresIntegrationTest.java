package com.vaultcore.wallet.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
@ActiveProfiles("postgres")
@Tag("postgres")
@EnabledIf("com.vaultcore.wallet.support.PostgresTestContainerSupport#isDockerAvailable")
public abstract class AbstractPostgresIntegrationTest extends AbstractWalletTestSupport {

    @DynamicPropertySource
    static void registerPgProperties(DynamicPropertyRegistry registry) {
        PostgresTestContainerSupport.registerProperties(registry);
    }
}
