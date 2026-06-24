package com.miscobros.notification.config;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("miscobros.notifications")
public class NotificationDeliveryProperties {
    private final Delivery delivery = new Delivery();
    private final Aws aws = new Aws();
    private final Twilio twilio = new Twilio();

    public Delivery delivery() {
        return delivery;
    }

    public Delivery getDelivery() {
        return delivery;
    }

    public Aws aws() {
        return aws;
    }

    public Aws getAws() {
        return aws;
    }

    public Twilio twilio() {
        return twilio;
    }

    public Twilio getTwilio() {
        return twilio;
    }

    public static class Delivery {
        private String provider;
        private String portalBaseUrl;
        private Set<String> enabledChannels = new LinkedHashSet<>();
        private boolean emailEnabled;
        private boolean smsEnabled = false;

        public String provider() {
            return provider;
        }

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public String portalBaseUrl() {
            return portalBaseUrl;
        }

        public String getPortalBaseUrl() {
            return portalBaseUrl;
        }

        public void setPortalBaseUrl(String portalBaseUrl) {
            this.portalBaseUrl = portalBaseUrl;
        }

        public Set<String> enabledChannels() {
            return enabledChannels;
        }

        public Set<String> getEnabledChannels() {
            return enabledChannels;
        }

        public void setEnabledChannels(Set<String> enabledChannels) {
            this.enabledChannels = enabledChannels;
        }

        public boolean emailEnabled() {
            return emailEnabled;
        }

        public boolean isEmailEnabled() {
            return emailEnabled;
        }

        public void setEmailEnabled(boolean emailEnabled) {
            this.emailEnabled = emailEnabled;
        }

        public boolean smsEnabled() {
            return smsEnabled;
        }

        public boolean isSmsEnabled() {
            return smsEnabled;
        }

        public void setSmsEnabled(boolean smsEnabled) {
            this.smsEnabled = smsEnabled;
        }

        public boolean isChannelEnabled(String channel) {
            String normalizedChannel = channel.toUpperCase(Locale.ROOT);
            if (enabledChannels == null) {
                return false;
            }
            boolean listedAsEnabled = enabledChannels.stream()
                .anyMatch(enabledChannel -> enabledChannel.equalsIgnoreCase(normalizedChannel));
            return listedAsEnabled && switch (normalizedChannel) {
                case "EMAIL" -> emailEnabled;
                case "SMS" -> smsEnabled;
                default -> false;
            };
        }
    }

    public static class Aws {
        private String region;
        private String accessKeyId;
        private String secretAccessKey;
        private final Ses ses = new Ses();

        public String region() {
            return region;
        }

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }

        public String accessKeyId() {
            return accessKeyId;
        }

        public String getAccessKeyId() {
            return accessKeyId;
        }

        public void setAccessKeyId(String accessKeyId) {
            this.accessKeyId = accessKeyId;
        }

        public String secretAccessKey() {
            return secretAccessKey;
        }

        public String getSecretAccessKey() {
            return secretAccessKey;
        }

        public void setSecretAccessKey(String secretAccessKey) {
            this.secretAccessKey = secretAccessKey;
        }

        public Ses ses() {
            return ses;
        }

        public Ses getSes() {
            return ses;
        }

    }

    public static class Ses {
        private String fromEmail;
        private String fromName;
        private String replyToEmail;

        public String fromEmail() {
            return fromEmail;
        }

        public String getFromEmail() {
            return fromEmail;
        }

        public void setFromEmail(String fromEmail) {
            this.fromEmail = fromEmail;
        }

        public String fromName() {
            return fromName;
        }

        public String getFromName() {
            return fromName;
        }

        public void setFromName(String fromName) {
            this.fromName = fromName;
        }

        public String replyToEmail() {
            return replyToEmail;
        }

        public String getReplyToEmail() {
            return replyToEmail;
        }

        public void setReplyToEmail(String replyToEmail) {
            this.replyToEmail = replyToEmail;
        }
    }

    public static class Twilio {
        private String accountSid;
        private String authToken;
        private String messagingServiceSid;
        private String fromPhoneNumber;
        private String defaultCountryCode;

        public String accountSid() {
            return accountSid;
        }

        public String getAccountSid() {
            return accountSid;
        }

        public void setAccountSid(String accountSid) {
            this.accountSid = accountSid;
        }

        public String authToken() {
            return authToken;
        }

        public String getAuthToken() {
            return authToken;
        }

        public void setAuthToken(String authToken) {
            this.authToken = authToken;
        }

        public String messagingServiceSid() {
            return messagingServiceSid;
        }

        public String getMessagingServiceSid() {
            return messagingServiceSid;
        }

        public void setMessagingServiceSid(String messagingServiceSid) {
            this.messagingServiceSid = messagingServiceSid;
        }

        public String fromPhoneNumber() {
            return fromPhoneNumber;
        }

        public String getFromPhoneNumber() {
            return fromPhoneNumber;
        }

        public void setFromPhoneNumber(String fromPhoneNumber) {
            this.fromPhoneNumber = fromPhoneNumber;
        }

        public String defaultCountryCode() {
            return defaultCountryCode;
        }

        public String getDefaultCountryCode() {
            return defaultCountryCode;
        }

        public void setDefaultCountryCode(String defaultCountryCode) {
            this.defaultCountryCode = defaultCountryCode;
        }
    }
}
