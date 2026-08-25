package com.aiagent.platform.voice;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Verifies Twilio's {@code X-Twilio-Signature} webhook header -- Twilio's own documented
 * algorithm: HMAC-SHA1 (auth token as key) over the exact request URL followed by every POST
 * parameter's key+value, sorted alphabetically by key, concatenated with no separator; the
 * result is base64-encoded and compared to the header. An invalid or missing signature is
 * rejected before the payload is ever trusted, mirroring {@code
 * WhatsAppWebhookService}'s identical HMAC verification for Meta.
 */
@Component
public class TwilioSignatureValidator {

    private static final String HMAC_ALGORITHM = "HmacSHA1";

    public boolean isValid(String authToken, String fullRequestUrl, Map<String, String> formParams, String signatureHeader) {
        if (signatureHeader == null || signatureHeader.isBlank() || authToken == null || authToken.isBlank()) {
            return false;
        }
        String expected = compute(authToken, fullRequestUrl, formParams);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signatureHeader.getBytes(StandardCharsets.UTF_8));
    }

    private String compute(String authToken, String fullRequestUrl, Map<String, String> formParams) {
        StringBuilder data = new StringBuilder(fullRequestUrl);
        for (Map.Entry<String, String> entry : new TreeMap<>(formParams).entrySet()) {
            data.append(entry.getKey()).append(entry.getValue() == null ? "" : entry.getValue());
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(authToken.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new InvalidTelephonySignatureException("Voice webhook signature could not be computed");
        }
    }
}
