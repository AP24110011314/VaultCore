package com.vaultcore.wallet.security;

import com.vaultcore.wallet.config.VaultCoreProperties;
import com.vaultcore.wallet.model.User;
import com.vaultcore.wallet.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthRateAndLockoutService {

    private static final class WindowCounter {
        volatile long windowEpochMinute;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long minute) {
            this.windowEpochMinute = minute;
        }
    }

    private final UserRepository userRepository;
    private final VaultCoreProperties props;
    private final ConcurrentHashMap<String, WindowCounter> ipFailureBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, WindowCounter> lookupRateBuckets = new ConcurrentHashMap<>();

    public AuthRateAndLockoutService(UserRepository userRepository, VaultCoreProperties props) {
        this.userRepository = userRepository;
        this.props = props;
    }

    @EventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onAuthenticationSuccess(AuthenticationSuccessEvent event) {
        Authentication auth = event.getAuthentication();
        if (auth == null || auth.getName() == null) {
            return;
        }
        String email = auth.getName().trim().toLowerCase(Locale.ROOT);
        userRepository.findByEmailIgnoreCase(email).ifPresent(user -> {
            user.setFailedAttempts(0);
            user.setLockedUntil(null);
            user.setLastLoginAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
            userRepository.save(user);
        });
        if (auth.getDetails() instanceof WebAuthenticationDetails details && details.getRemoteAddress() != null) {
            ipFailureBuckets.remove(details.getRemoteAddress());
        }
    }

    @EventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onAuthenticationFailure(AbstractAuthenticationFailureEvent event) {
        Authentication auth = event.getAuthentication();
        if (auth == null) {
            return;
        }
        if (auth.getDetails() instanceof WebAuthenticationDetails details && details.getRemoteAddress() != null) {
            recordIpFailure(details.getRemoteAddress());
        }
        // Only count BadCredentials against failed_attempts so already-locked accounts keep original locked_until
        if (!(event.getException() instanceof BadCredentialsException) || event.getException() instanceof LockedException) {
            return;
        }
        Object principal = auth.getPrincipal();
        if (!(principal instanceof String emailRaw) || emailRaw.isBlank()) {
            return;
        }
        String email = emailRaw.trim().toLowerCase(Locale.ROOT);
        int maxAttempts = Math.max(1, props.getAuth().getMaxFailedAttempts());
        int lockoutMinutes = Math.max(1, props.getAuth().getLockoutMinutes());

        userRepository.findByEmailIgnoreCase(email).ifPresent(user -> {
            Instant now = Instant.now();
            if (user.isLockedAt(now)) {
                return;
            }
            int nextAttempts = (user.getLockedUntil() != null ? 0 : user.getFailedAttempts()) + 1;
            if (user.getLockedUntil() != null && !user.getLockedUntil().isAfter(now)) {
                user.setLockedUntil(null);
            }
            user.setFailedAttempts(nextAttempts);
            if (nextAttempts >= maxAttempts) {
                user.setLockedUntil(now.plus(lockoutMinutes, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MICROS));
            }
            userRepository.save(user);
        });
    }

    public boolean isIpThrottled(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) {
            return false;
        }
        WindowCounter wc = ipFailureBuckets.get(ipAddress);
        if (wc == null) {
            return false;
        }
        long nowMinute = Instant.now().getEpochSecond() / 60L;
        if (wc.windowEpochMinute != nowMinute) {
            return false;
        }
        int limit = Math.max(1, props.getAuth().getIpThrottlePerMinute());
        return wc.count.get() >= limit;
    }

    public void recordIpFailure(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) {
            return;
        }
        incrementBucket(ipFailureBuckets, ipAddress);
    }

    public boolean tryConsumeLookupQuota(String actorKey) {
        if (actorKey == null || actorKey.isBlank()) {
            return false;
        }
        int limit = Math.max(1, props.getAuth().getLookupRateLimitPerMinute());
        int current = incrementBucket(lookupRateBuckets, actorKey);
        return current <= limit;
    }

    public void resetIpThrottle() {
        ipFailureBuckets.clear();
        lookupRateBuckets.clear();
    }

    private int incrementBucket(ConcurrentHashMap<String, WindowCounter> map, String key) {
        long nowMinute = Instant.now().getEpochSecond() / 60L;
        WindowCounter wc = map.compute(key, (k, existing) -> {
            if (existing == null || existing.windowEpochMinute != nowMinute) {
                return new WindowCounter(nowMinute);
            }
            return existing;
        });
        return wc.count.incrementAndGet();
    }
}
