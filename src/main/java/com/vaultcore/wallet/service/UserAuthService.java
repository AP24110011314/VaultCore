package com.vaultcore.wallet.service;

import com.vaultcore.wallet.config.VaultCoreProperties;
import com.vaultcore.wallet.dto.response.UserResponseDto;
import com.vaultcore.wallet.enums.AccountType;
import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.exception.ConflictException;
import com.vaultcore.wallet.exception.ResourceNotFoundException;
import com.vaultcore.wallet.model.Account;
import com.vaultcore.wallet.model.Asset;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.AccountRepository;
import com.vaultcore.wallet.repository.AssetRepository;
import com.vaultcore.wallet.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles password policy validation, self-registration, password changes,
 * and admin credential/account-status management. Never logs raw passwords.
 */
@Service
public class UserAuthService {

    private static final Logger log = LoggerFactory.getLogger(UserAuthService.class);
    private static final int MIN_PASSWORD_LENGTH = 10;
    private static final int MAX_PASSWORD_LENGTH = 100;
    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "password", "password123", "password1234", "1234567890", "123456789012",
            "qwerty1234", "qwerty12345", "admin12345", "admin123456",
            "letmein1234", "welcome1234", "vaultcore123", "changeme123"
    );

    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final AccountRepository accountRepository;
    private final PasswordEncoder passwordEncoder;
    private final VaultCoreProperties properties;

    public UserAuthService(UserRepository userRepository,
                           AssetRepository assetRepository,
                           AccountRepository accountRepository,
                           PasswordEncoder passwordEncoder,
                           VaultCoreProperties properties) {
        this.userRepository = userRepository;
        this.assetRepository = assetRepository;
        this.accountRepository = accountRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    public void validatePasswordStrength(String rawPassword, String email) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("Password must not be blank");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
        if (rawPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be at most " + MAX_PASSWORD_LENGTH + " characters long");
        }
        String lowerPassword = rawPassword.trim().toLowerCase(Locale.ROOT);
        if (COMMON_PASSWORDS.contains(lowerPassword)) {
            throw new IllegalArgumentException("Password is too common; please choose a stronger password");
        }
        if (email != null && !email.isBlank()) {
            String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
            if (lowerPassword.equals(normalizedEmail)) {
                throw new IllegalArgumentException("Password must not match your email address");
            }
            int atIndex = normalizedEmail.indexOf('@');
            if (atIndex > 2) {
                String localPart = normalizedEmail.substring(0, atIndex);
                if (lowerPassword.equals(localPart)) {
                    throw new IllegalArgumentException("Password must not match your email username");
                }
            }
        }
    }

    @Transactional
    public Optional<UserResponseDto> registerUser(String name, String email, String rawPassword) {
        if (!properties.getAuth().isRegistrationEnabled()) {
            throw new AccessDeniedException("Self-registration is disabled");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name is required");
        }
        if (email == null || email.isBlank() || !email.contains("@")) {
            throw new IllegalArgumentException("A valid email address is required");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        validatePasswordStrength(rawPassword, normalizedEmail);

        if (userRepository.findByEmailIgnoreCase(normalizedEmail).isPresent()) {
            // Return empty so caller can show a neutral response without leaking account existence.
            log.info("Registration request received for an existing account identifier");
            return Optional.empty();
        }

        User user = new User(null, name.trim(), normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole(Role.USER);
        user.setEnabled(true);
        user = userRepository.save(user);

        List<Asset> assets = assetRepository.findAll();
        for (Asset asset : assets) {
            Account account = new Account(null, user, asset, AccountType.USER, 0L);
            accountRepository.save(account);
        }

        log.info("Registered new USER account userId={}", user.getId());
        return Optional.of(toDto(user));
    }

    @Transactional
    public void changePassword(String email, String currentPassword, String newPassword) {
        User user = userRepository.findByEmailIgnoreCase(email.trim())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (currentPassword == null || user.getPasswordHash() == null
                || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        validatePasswordStrength(newPassword, user.getEmail());
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("New password must be different from your current password");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        log.info("Password changed by user userId={}", user.getId());
    }

    @Transactional
    public UserResponseDto adminSetPassword(UUID userId, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        validatePasswordStrength(newPassword, user.getEmail());
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);
        log.info("Administrator updated password for userId={}", user.getId());
        return toDto(user);
    }

    @Transactional
    public UserResponseDto adminSetEnabled(UUID userId, boolean enabled, String actingAdminEmail) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!enabled && actingAdminEmail != null && user.getEmail().equalsIgnoreCase(actingAdminEmail.trim())) {
            throw new ConflictException("You cannot disable your own administrator account");
        }
        user.setEnabled(enabled);
        if (enabled) {
            user.setFailedAttempts(0);
            user.setLockedUntil(null);
        }
        userRepository.save(user);
        log.info("Administrator set enabled={} for userId={}", enabled, user.getId());
        return toDto(user);
    }

    public UserResponseDto toDto(User user) {
        return new UserResponseDto(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole() != null ? user.getRole().name() : "USER",
                user.isEnabled(),
                user.getPasswordHash() != null && !user.getPasswordHash().isBlank(),
                user.isLockedAt(Instant.now())
        );
    }
}
