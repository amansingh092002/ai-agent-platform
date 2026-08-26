package com.aiagent.platform.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration for {@link RateLimitFilter}, bound from {@code app.rate-limit.*} (see
 * application.yaml). Defaults are chosen to be generous enough that no legitimate user (or this
 * project's own MockMvc-driven test suite, which sends every request from the same synthetic
 * client address) ever accidentally trips them, while still meaningfully bounding automated
 * abuse -- a real credential-stuffing attempt needs far more than a few dozen tries per minute
 * per IP to be effective, and a legitimate user essentially never approaches these numbers.
 */
@Component
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;
    private Limit login = new Limit(20, 60);
    private Limit register = new Limit(10, 60);
    private Limit forgotPassword = new Limit(10, 60);
    private Limit publicChat = new Limit(30, 60);
    private Limit whatsappWebhook = new Limit(120, 60);
    private Limit voiceWebhook = new Limit(300, 60);
    private Limit instagramWebhook = new Limit(120, 60);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Limit getLogin() {
        return login;
    }

    public void setLogin(Limit login) {
        this.login = login;
    }

    public Limit getRegister() {
        return register;
    }

    public void setRegister(Limit register) {
        this.register = register;
    }

    public Limit getForgotPassword() {
        return forgotPassword;
    }

    public void setForgotPassword(Limit forgotPassword) {
        this.forgotPassword = forgotPassword;
    }

    public Limit getPublicChat() {
        return publicChat;
    }

    public void setPublicChat(Limit publicChat) {
        this.publicChat = publicChat;
    }

    public Limit getWhatsappWebhook() {
        return whatsappWebhook;
    }

    public void setWhatsappWebhook(Limit whatsappWebhook) {
        this.whatsappWebhook = whatsappWebhook;
    }

    public Limit getVoiceWebhook() {
        return voiceWebhook;
    }

    public Limit getInstagramWebhook() {
        return instagramWebhook;
    }

    public void setInstagramWebhook(Limit instagramWebhook) {
        this.instagramWebhook = instagramWebhook;
    }

    public void setVoiceWebhook(Limit voiceWebhook) {
        this.voiceWebhook = voiceWebhook;
    }

    /** One endpoint's configured {@code maxRequests} per {@code windowSeconds}. */
    public static class Limit {

        private int maxRequests;
        private int windowSeconds;

        public Limit() {
        }

        public Limit(int maxRequests, int windowSeconds) {
            this.maxRequests = maxRequests;
            this.windowSeconds = windowSeconds;
        }

        public int getMaxRequests() {
            return maxRequests;
        }

        public void setMaxRequests(int maxRequests) {
            this.maxRequests = maxRequests;
        }

        public int getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(int windowSeconds) {
            this.windowSeconds = windowSeconds;
        }

        public Duration windowDuration() {
            return Duration.ofSeconds(windowSeconds);
        }
    }
}
