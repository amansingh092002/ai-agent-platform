package com.aiagent.platform.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

/** Plain unit test -- no Spring context, no database. Proves the AES-GCM round trip and every safe-failure path, never leaking key material or plaintext in an exception message. */
class TokenEncryptorTest {

    private static final String VALID_KEY = validBase64Key();

    private static String validBase64Key() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Test
    void encryptThenDecryptRoundTripsTheOriginalPlaintext() {
        TokenEncryptor encryptor = new TokenEncryptor(VALID_KEY);

        String encrypted = encryptor.encrypt("ya29.a0Af-real-looking-access-token");

        assertThat(encrypted).isNotEqualTo("ya29.a0Af-real-looking-access-token");
        assertThat(encryptor.decrypt(encrypted)).isEqualTo("ya29.a0Af-real-looking-access-token");
    }

    @Test
    void encryptingTheSamePlaintextTwiceProducesDifferentCiphertextEachTime() {
        TokenEncryptor encryptor = new TokenEncryptor(VALID_KEY);

        String first = encryptor.encrypt("same-plaintext");
        String second = encryptor.encrypt("same-plaintext");

        // A fresh random IV per call -- required for GCM's security guarantees.
        assertThat(first).isNotEqualTo(second);
        assertThat(encryptor.decrypt(first)).isEqualTo("same-plaintext");
        assertThat(encryptor.decrypt(second)).isEqualTo("same-plaintext");
    }

    @Test
    void missingKeyFailsSafelyWithoutLeakingAnythingSensitive() {
        TokenEncryptor encryptor = new TokenEncryptor("");

        assertThatThrownBy(() -> encryptor.encrypt("some-token"))
                .isInstanceOf(CalendarEncryptionNotConfiguredException.class)
                .hasMessageContaining("APP_CALENDAR_ENCRYPTION_KEY")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("some-token"));
    }

    @Test
    void aKeyOfTheWrongLengthFailsSafely() {
        String tooShortKey = Base64.getEncoder().encodeToString(new byte[16]);
        TokenEncryptor encryptor = new TokenEncryptor(tooShortKey);

        assertThatThrownBy(() -> encryptor.encrypt("some-token"))
                .isInstanceOf(CalendarEncryptionNotConfiguredException.class)
                .hasMessageContaining("32 bytes");
    }

    @Test
    void nonBase64KeyFailsSafely() {
        TokenEncryptor encryptor = new TokenEncryptor("not valid base64 !!!");

        assertThatThrownBy(() -> encryptor.encrypt("some-token"))
                .isInstanceOf(CalendarEncryptionNotConfiguredException.class);
    }

    @Test
    void tamperedCiphertextFailsToDecryptRatherThanReturningGarbageSilently() {
        TokenEncryptor encryptor = new TokenEncryptor(VALID_KEY);
        String encrypted = encryptor.encrypt("a-refresh-token");
        byte[] raw = Base64.getDecoder().decode(encrypted);
        raw[raw.length - 1] ^= 0x01; // flip a bit inside the GCM auth tag / ciphertext
        String tampered = Base64.getEncoder().encodeToString(raw);

        assertThatThrownBy(() -> encryptor.decrypt(tampered))
                .isInstanceOf(CalendarEncryptionNotConfiguredException.class);
    }

    @Test
    void decryptingWithADifferentKeyThanItWasEncryptedWithFails() {
        TokenEncryptor encryptor = new TokenEncryptor(VALID_KEY);
        String encrypted = encryptor.encrypt("a-refresh-token");
        TokenEncryptor differentKeyEncryptor = new TokenEncryptor(validBase64Key());

        assertThatThrownBy(() -> differentKeyEncryptor.decrypt(encrypted))
                .isInstanceOf(CalendarEncryptionNotConfiguredException.class);
    }
}
