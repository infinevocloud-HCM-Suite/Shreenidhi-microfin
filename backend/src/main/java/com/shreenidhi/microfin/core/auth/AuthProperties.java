package com.shreenidhi.microfin.core.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Auth lockout, password policy, and first-admin bootstrap settings bound from {@code app.auth}. */
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    private Lockout lockout = new Lockout();
    private Password password = new Password();
    private BootstrapAdmin bootstrapAdmin = new BootstrapAdmin();
    private Refresh refresh = new Refresh();
    private PasswordReset passwordReset = new PasswordReset();
    private long sessionCheckSeconds = 30;

    public Lockout getLockout() {
        return lockout;
    }

    public void setLockout(Lockout lockout) {
        this.lockout = lockout;
    }

    public Password getPassword() {
        return password;
    }

    public void setPassword(Password password) {
        this.password = password;
    }

    public BootstrapAdmin getBootstrapAdmin() {
        return bootstrapAdmin;
    }

    public void setBootstrapAdmin(BootstrapAdmin bootstrapAdmin) {
        this.bootstrapAdmin = bootstrapAdmin;
    }

    public Refresh getRefresh() {
        return refresh;
    }

    public void setRefresh(Refresh refresh) {
        this.refresh = refresh;
    }

    public PasswordReset getPasswordReset() {
        return passwordReset;
    }

    public void setPasswordReset(PasswordReset passwordReset) {
        this.passwordReset = passwordReset;
    }

    public long getSessionCheckSeconds() {
        return sessionCheckSeconds;
    }

    public void setSessionCheckSeconds(long sessionCheckSeconds) {
        this.sessionCheckSeconds = sessionCheckSeconds;
    }

    /** Refresh-token grace and purge configuration. */
    public static class Refresh {
        private long reuseGraceSeconds = 10;
        private int purgeAfterDays = 30;

        public long getReuseGraceSeconds() {
            return reuseGraceSeconds;
        }

        public void setReuseGraceSeconds(long reuseGraceSeconds) {
            this.reuseGraceSeconds = reuseGraceSeconds;
        }

        public int getPurgeAfterDays() {
            return purgeAfterDays;
        }

        public void setPurgeAfterDays(int purgeAfterDays) {
            this.purgeAfterDays = purgeAfterDays;
        }
    }

    /** Account lockout configuration. */
    public static class Lockout {
        private int maxFailures = 5;
        private long lockMinutes = 15;

        public int getMaxFailures() {
            return maxFailures;
        }

        public void setMaxFailures(int maxFailures) {
            this.maxFailures = maxFailures;
        }

        public long getLockMinutes() {
            return lockMinutes;
        }

        public void setLockMinutes(long lockMinutes) {
            this.lockMinutes = lockMinutes;
        }
    }

    /** Password complexity policy configuration. */
    public static class Password {
        private int minLength = 10;
        private int maxLength = 64;

        public int getMinLength() {
            return minLength;
        }

        public void setMinLength(int minLength) {
            this.minLength = minLength;
        }

        public int getMaxLength() {
            return maxLength;
        }

        public void setMaxLength(int maxLength) {
            this.maxLength = maxLength;
        }
    }

    /** Environment-supplied first administrator settings. */
    public static class BootstrapAdmin {
        private String username = "";
        private String email = "";
        private String name = "Administrator";
        private String password = "";

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    /** Self-service forgot-password email link configuration (T-40). */
    public static class PasswordReset {
        private String baseUrl = "http://localhost:5173";
        private long ttlMinutes = 15;
        private long cooldownSeconds = 60;
        private int purgeAfterDays = 30;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public long getTtlMinutes() {
            return ttlMinutes;
        }

        public void setTtlMinutes(long ttlMinutes) {
            this.ttlMinutes = ttlMinutes;
        }

        public long getCooldownSeconds() {
            return cooldownSeconds;
        }

        public void setCooldownSeconds(long cooldownSeconds) {
            this.cooldownSeconds = cooldownSeconds;
        }

        public int getPurgeAfterDays() {
            return purgeAfterDays;
        }

        public void setPurgeAfterDays(int purgeAfterDays) {
            this.purgeAfterDays = purgeAfterDays;
        }
    }
}
