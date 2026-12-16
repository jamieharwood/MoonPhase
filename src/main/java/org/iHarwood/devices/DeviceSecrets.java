package org.iHarwood.devices;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;

/** Owner keys, device secrets and pairing codes. Only hashes are persisted. */
public final class DeviceSecrets {

    /** Eight characters, no 0/O/1/I, so a code can be typed off a small screen. */
    static final char[] CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private DeviceSecrets() {}

    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required", e);
        }
    }

    /** Constant-time comparison of a secret with the hex hash that was stored. */
    public static boolean matches(String secret, String hash) {
        if (secret == null || hash == null || hash.isEmpty()) return false;
        byte[] actual = sha256(secret).getBytes(StandardCharsets.UTF_8);
        byte[] expected = hash.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(actual, expected);
    }

    public static String pairingCode() {
        byte[] bytes = new byte[CODE_ALPHABET.length == 0 ? 0 : 8];
        RANDOM.nextBytes(bytes);
        char[] out = new char[8];
        for (int i = 0; i < out.length; i++) {
            out[i] = CODE_ALPHABET[(bytes[i] & 0xff) % CODE_ALPHABET.length];
        }
        return new String(out);
    }

    public static String pollToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }

    public static String deviceSecret() {
        return UUID.randomUUID().toString();
    }

    public static boolean ownerKey(String key) {
        if (key == null) return false;
        try {
            UUID parsed = UUID.fromString(key.trim());
            return parsed.toString().equalsIgnoreCase(key.trim());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Hardware ids and browser UUIDs. Not a secret. */
    public static boolean deviceId(String id) {
        return id != null && id.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{7,79}");
    }

    public static String cleanName(String name, String fallback) {
        if (name == null) return fallback;
        String cleaned = name.replaceAll("\\p{Cntrl}", "").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned;
    }

    public static String cleanModel(String model) {
        if (model == null) return "display";
        String cleaned = model.trim().toLowerCase();
        if (!cleaned.matches("[a-z0-9][a-z0-9._-]{0,63}")) return "display";
        return cleaned;
    }

    public static String cleanFirmware(String firmware) {
        if (firmware == null || firmware.isBlank()) return "";
        String cleaned = firmware.replaceAll("\\p{Cntrl}", "").trim();
        return cleaned.length() > 32 ? cleaned.substring(0, 32) : cleaned;
    }
}
