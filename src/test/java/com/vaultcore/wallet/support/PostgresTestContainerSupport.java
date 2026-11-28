package com.vaultcore.wallet.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

public final class PostgresTestContainerSupport {

    private static volatile PostgreSQLContainer postgresContainer;

    private PostgresTestContainerSupport() {
    }

    public static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable t) {
            return false;
        }
    }

    public static synchronized PostgreSQLContainer getContainer() {
        if (postgresContainer == null) {
            postgresContainer = new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("vaultcore")
                    .withUsername("postgres")
                    .withPassword("postgres");
            postgresContainer.start();
        }
        return postgresContainer;
    }

    public static void registerProperties(DynamicPropertyRegistry registry) {
        PostgreSQLContainer container = getContainer();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }
}
