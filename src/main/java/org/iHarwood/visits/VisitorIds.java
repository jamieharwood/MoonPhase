package org.iHarwood.visits;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;

/**
 * Anonymous visitor IDs for counting unique visitors without cookies or storing IP addresses:
 * a SHA-256 of a random salt, the IP address and the browser's user agent. The salt is new
 * each UTC day and only ever held in memory, so an ID can't be traced back to an IP address,
 * and the same person gets a different ID the next day (unique visitors are counted per day).
 */
public final class VisitorIds {

    private final SecureRandom random = new SecureRandom();
    private LocalDate saltDay;
    private byte[] salt;

    /** A 16-hex-digit ID for this IP and user agent today. */
    public synchronized String idFor(String ip, String userAgent, LocalDate today) {
        if (!today.equals(saltDay)) {
            salt = new byte[32];
            random.nextBytes(salt);
            saltDay = today;
        }
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(salt);
            sha.update((ip + "\n" + userAgent).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sha.digest(), 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String idFor(String ip, String userAgent) {
        return idFor(ip, userAgent, LocalDate.now(ZoneOffset.UTC));
    }
}
