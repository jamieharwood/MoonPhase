package org.iHarwood.devices;

/** A device API failure. {@code code} is a stable token the page translates. */
public final class DeviceException extends RuntimeException {

    private final int status;
    private final Long retryAfterSeconds;

    public DeviceException(int status, String code) {
        this(status, code, null);
    }

    public DeviceException(int status, String code, Long retryAfterSeconds) {
        super(code);
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int status() {
        return status;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
