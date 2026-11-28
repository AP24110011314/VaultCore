package com.vaultcore.wallet.config;

import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.AccountRepository;
import com.vaultcore.wallet.repository.AssetRepository;
import com.vaultcore.wallet.repository.UserRepository;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(1)
public class AuthBootstrapRunner implements ApplicationRunner {

    public static final String DEV_DEFAULT_ADMIN_EMAIL = "admin@vaultcore.local";
    public static final String DEV_DEFAULT_ADMIN_PASSWORD = "VaultCoreAdmin!2026";
    public static final String DEV_DEFAULT_SEED_PASSWORD = "VaultCoreUser!2026";

    private static final Logger log = LoggerFactory.getLogger(AuthBootstrapRunner.class);

    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final AccountRepository accountRepository;
    private final PasswordEncoder passwordEncoder;
    private final VaultCoreProperties props;
    private final Environment env;

    public AuthBootstrapRunner(
            UserRepository userRepository,
            AssetRepository assetRepository,
            AccountRepository accountRepository,
            PasswordEncoder passwordEncoder,
            VaultCoreProperties props,
            Environment env) {
        this.userRepository = userRepository;
        this.assetRepository = assetRepository;
        this.accountRepository = accountRepository;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
        this.env = env;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        bootstrapAdmin();
    }

    public void bootstrapAdmin() {
        boolean isProd = env.acceptsProfiles(Profiles.of("prod"));
        String adminEmail = props.getSecurity().getAdminEmail();
        if (adminEmail == null || adminEmail.isBlank()) {
            adminEmail = DEV_DEFAULT_ADMIN_EMAIL;
        }
        adminEmail = adminEmail.trim().toLowerCase(Locale.ROOT);
        String adminPassword = props.getSecurity().getAdminPassword();
        String seedPassword = props.getSecurity().getSeedPassword();

        if (isProd) {
            if (adminPassword == null || adminPassword.isBlank() || adminPassword.length() < 12
                    || DEV_DEFAULT_ADMIN_PASSWORD.equals(adminPassword)) {
                throw new IllegalStateException(
                        "VAULTCORE_ADMIN_PASSWORD must be set in prod profile, at least 12 characters, and must not equal the dev default.");
            }
        } else {
            if (DEV_DEFAULT_ADMIN_EMAIL.equals(adminEmail)
                    || DEV_DEFAULT_ADMIN_PASSWORD.equals(adminPassword)
                    || DEV_DEFAULT_SEED_PASSWORD.equals(seedPassword)) {
                log.warn("SECURITY WARNING: Running with default development credentials. "
                        + "Set VAULTCORE_ADMIN_EMAIL, VAULTCORE_ADMIN_PASSWORD, and VAULTCORE_SEED_PASSWORD before deployment.");
            }
        }

        String finalAdminEmail = adminEmail;
        User admin = userRepository.findByEmailIgnoreCase(finalAdminEmail)
                .orElseGet(() -> {
                    User created = new User(null, "VaultCore Admin", finalAdminEmail);
                    created.setRole(Role.ADMIN);
                    created.setEnabled(true);
                    return created;
                });

        // Idempotent bootstrap: set password only if missing, never overwrite an existing hash
        if ((admin.getPasswordHash() == null || admin.getPasswordHash().isBlank())
                && adminPassword != null && !adminPassword.isBlank()) {
            admin.setPasswordHash(passwordEncoder.encode(adminPassword));
        }
        admin.setRole(Role.ADMIN);
        admin = userRepository.save(admin);

        // Provision zero-balance accounts for all existing assets so admin dashboard stays tidy
        List<Asset> assets = assetRepository.findAll();
        for (Asset asset : assets) {
            if (accountRepository.findByUserIdAndAssetId(admin.getId(), asset.getId()).isEmpty()) {
                accountRepository.save(new Account(null, admin, asset, AccountType.USER, 0L));
            }
        }
    }
}
