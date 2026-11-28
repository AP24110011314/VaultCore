package com.vaultcore.wallet.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "vaultcore")
public class VaultCoreProperties {

    private final Security security = new Security();
    private final Auth auth = new Auth();

    public Security getSecurity() {
        return security;
    }

    public Auth getAuth() {
        return auth;
    }

    public static class Security {
        private String adminEmail = "admin@vaultcore.local";
        private String adminPassword = "";
        private String seedPassword = "";
        private boolean selfServiceTopup = false;

        public String getAdminEmail() { return adminEmail; }
        public void setAdminEmail(String adminEmail) { this.adminEmail = adminEmail; }

        public String getAdminPassword() { return adminPassword; }
        public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }

        public String getSeedPassword() { return seedPassword; }
        public void setSeedPassword(String seedPassword) { this.seedPassword = seedPassword; }

        public boolean isSelfServiceTopup() { return selfServiceTopup; }
        public void setSelfServiceTopup(boolean selfServiceTopup) { this.selfServiceTopup = selfServiceTopup; }
    }

    public static class Auth {
        private boolean registrationEnabled = true;
        private int maxFailedAttempts = 5;
        private int lockoutMinutes = 10;
        private int ipThrottlePerMinute = 20;
        private int lookupRateLimitPerMinute = 20;

        public boolean isRegistrationEnabled() { return registrationEnabled; }
        public void setRegistrationEnabled(boolean registrationEnabled) { this.registrationEnabled = registrationEnabled; }

        public int getMaxFailedAttempts() { return maxFailedAttempts; }
        public void setMaxFailedAttempts(int maxFailedAttempts) { this.maxFailedAttempts = maxFailedAttempts; }

        public int getLockoutMinutes() { return lockoutMinutes; }
        public void setLockoutMinutes(int lockoutMinutes) { this.lockoutMinutes = lockoutMinutes; }

        public int getIpThrottlePerMinute() { return ipThrottlePerMinute; }
        public void setIpThrottlePerMinute(int ipThrottlePerMinute) { this.ipThrottlePerMinute = ipThrottlePerMinute; }

        public int getLookupRateLimitPerMinute() { return lookupRateLimitPerMinute; }
        public void setLookupRateLimitPerMinute(int lookupRateLimitPerMinute) { this.lookupRateLimitPerMinute = lookupRateLimitPerMinute; }
    }
}
