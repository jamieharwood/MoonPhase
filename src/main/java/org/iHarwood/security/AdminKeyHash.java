package org.iHarwood.security;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * A salted, one-way hash of the admin key (PBKDF2-HMAC-SHA256), as stored in MongoDB.
 * The key itself is never stored: a hash can confirm a key someone enters, but cannot be
 * turned back into the key, even by someone who can read the database.
 *
 * @param iterations PBKDF2 rounds
 * @param salt       random per-hash salt
 * @param hash       the derived 256-bit value
 */
public record AdminKeyHash(int iterations, byte[] salt, byte[] hash) {

    public static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    public static final int ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** A new hash of {@code key} with a fresh random salt. */
    public static AdminKeyHash of(String key) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return new AdminKeyHash(ITERATIONS, salt, derive(key, salt, ITERATIONS));
    }

    /** Whether {@code key} is the key this was made from (constant-time comparison). */
    public boolean matches(String key) {
        if (key == null || key.isEmpty()) return false;
        return MessageDigest.isEqual(hash, derive(key, salt, iterations));
    }

    static byte[] derive(String key, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(key.toCharArray(), salt, iterations, HASH_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(ALGORITHM + " is not available", e);
        } finally {
            spec.clearPassword();
        }
    }

    /** "pbkdf2-sha256$iterations$salt$hash", base64; for logs and tests, never the key itself. */
    public String encoded() {
        Base64.Encoder b64 = Base64.getEncoder().withoutPadding();
        return "pbkdf2-sha256$" + iterations + "$" + b64.encodeToString(salt) + "$" + b64.encodeToString(hash);
    }

    public static AdminKeyHash decode(String encoded) {
        String[] parts = encoded.split("\\$");
        if (parts.length != 4 || !"pbkdf2-sha256".equals(parts[0])) {
            throw new IllegalArgumentException("Not a pbkdf2-sha256 admin key hash");
        }
        Base64.Decoder b64 = Base64.getDecoder();
        return new AdminKeyHash(Integer.parseInt(parts[1]), b64.decode(parts[2]), b64.decode(parts[3]));
    }

    @Override
    public String toString() {
        return "AdminKeyHash[pbkdf2-sha256, " + iterations + " iterations]";
    }
}
