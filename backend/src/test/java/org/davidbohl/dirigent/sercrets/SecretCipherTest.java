package org.davidbohl.dirigent.sercrets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private final byte[] key = new byte[32];

    SecretCipherTest() {
        new SecureRandom().nextBytes(key);
    }

    @Test
    void encryptsWithVersionPrefixAndFreshNonce() throws Exception {
        SecretCipher cipher = new SecretCipher(key);

        String first = cipher.encrypt("database-password", "secret-value");
        String second = cipher.encrypt("database-password", "secret-value");

        assertTrue(first.startsWith("v1:"));
        assertNotEquals(first, second);
        assertEquals("secret-value", cipher.decrypt("database-password", first));
    }

    @Test
    void bindsCiphertextToSecretIdentifierAndRejectsTampering() throws Exception {
        SecretCipher cipher = new SecretCipher(key);
        String encrypted = cipher.encrypt("database-password", "secret-value");

        assertThrows(GeneralSecurityException.class,
                () -> cipher.decrypt("different-secret", encrypted));

        byte[] payload = Base64.getUrlDecoder().decode(encrypted.substring("v1:".length()));
        payload[payload.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
        assertThrows(GeneralSecurityException.class, () -> cipher.decrypt("database-password", tampered));
    }

    @Test
    void preservesAnIntentionallyEmptyValue() throws Exception {
        SecretCipher cipher = new SecretCipher(key);

        assertEquals("", cipher.decrypt("empty", cipher.encrypt("empty", "")));
    }
}