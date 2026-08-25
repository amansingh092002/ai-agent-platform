package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/** Covers the phase's own explicit security checklist item "invalid telephony signature." */
class TwilioSignatureValidatorTest {

    private final TwilioSignatureValidator validator = new TwilioSignatureValidator();

    private String realSignature(String authToken, String url, Map<String, String> params) throws Exception {
        StringBuilder data = new StringBuilder(url);
        for (Map.Entry<String, String> entry : new TreeMap<>(params).entrySet()) {
            data.append(entry.getKey()).append(entry.getValue());
        }
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(authToken.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        return Base64.getEncoder().encodeToString(mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aCorrectlyComputedSignatureIsValid() throws Exception {
        String url = "https://app.example.com/api/public/voice/incoming";
        Map<String, String> params = Map.of("CallSid", "CA123", "From", "+15551234567", "To", "+15557654321");
        String signature = realSignature("auth-token", url, params);

        assertThat(validator.isValid("auth-token", url, params, signature)).isTrue();
    }

    @Test
    void aTamperedParameterInvalidatesTheSignature() throws Exception {
        String url = "https://app.example.com/api/public/voice/incoming";
        Map<String, String> params = Map.of("CallSid", "CA123", "From", "+15551234567", "To", "+15557654321");
        String signature = realSignature("auth-token", url, params);

        Map<String, String> tampered = Map.of("CallSid", "CA123", "From", "+19999999999", "To", "+15557654321");
        assertThat(validator.isValid("auth-token", url, tampered, signature)).isFalse();
    }

    @Test
    void theWrongAuthTokenInvalidatesTheSignature() throws Exception {
        String url = "https://app.example.com/api/public/voice/incoming";
        Map<String, String> params = Map.of("CallSid", "CA123");
        String signature = realSignature("auth-token", url, params);

        assertThat(validator.isValid("wrong-token", url, params, signature)).isFalse();
    }

    @Test
    void aMissingSignatureHeaderIsInvalid() {
        assertThat(validator.isValid("auth-token", "https://app.example.com/x", Map.of(), null)).isFalse();
        assertThat(validator.isValid("auth-token", "https://app.example.com/x", Map.of(), "")).isFalse();
    }

    @Test
    void aBlankAuthTokenIsInvalid() {
        assertThat(validator.isValid("", "https://app.example.com/x", Map.of(), "some-signature")).isFalse();
        assertThat(validator.isValid(null, "https://app.example.com/x", Map.of(), "some-signature")).isFalse();
    }
}
