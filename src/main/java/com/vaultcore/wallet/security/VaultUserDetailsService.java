package com.vaultcore.wallet.security;

import com.vaultcore.wallet.enums.Role;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.UserRepository;
import java.time.Instant;
import java.util.Locale;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VaultUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public VaultUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (username == null || username.isBlank()) {
            throw new UsernameNotFoundException("Invalid credentials");
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalized)
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));

        // Users without a password hash cannot authenticate
        if (user.getPasswordHash() == null || user.getPasswordHash().isBlank()) {
            throw new UsernameNotFoundException("Invalid credentials");
        }

        boolean accountNonLocked = !user.isLockedAt(Instant.now());
        String roleName = (user.getRole() != null ? user.getRole() : Role.USER).name();

        return org.springframework.security.core.userdetails.User.builder()
                .username(user.getEmail())
                .password(user.getPasswordHash())
                .roles(roleName)
                .disabled(!user.isEnabled())
                .accountLocked(!accountNonLocked)
                .build();
    }
}
