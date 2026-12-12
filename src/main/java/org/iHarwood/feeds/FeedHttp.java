package org.iHarwood.feeds;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Shared HTTP client for upstream feeds. Connect timeout is 10 seconds and the whole
 * response must arrive within 15 seconds. Bodies larger than {@link #MAX_RESPONSE_BYTES}
 * are rejected so a runaway payload cannot be cached.
 */
@Component
public class FeedHttp {

    public static final String USER_AGENT = "Orbitly/1.0 (https://getorbitly.app)";

    /** Enough for the full Ovation grid (about 1 MB) with room to spare, and no more. */
    static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    /** Error bodies are only kept long enough to read a throttle message. */
    static final int ERROR_SNIPPET_BYTES = 4 * 1024;

    /**
     * A non-2xx response. {@link #status()} is the HTTP status, {@link #retryAfter()} is the
     * raw {@code Retry-After} header (null when the server did not send one), and {@link #body()}
     * is the start of the response body.
     */
    public static final class UpstreamException extends IOException {
        private final int status;
        private final String retryAfter;
        private final String body;

        public UpstreamException(int status, URI uri, String retryAfter, String body) {
            super("HTTP " + status + " from " + uri);
            this.status = status;
            this.retryAfter = retryAfter;
            this.body = body == null ? "" : body;
        }

        public int status() {
            return status;
        }

        public String retryAfter() {
            return retryAfter;
        }

        public String body() {
            return body;
        }
    }

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final HttpClient client;
    private final Duration requestTimeout;
    private final int maxBytes;

    @Autowired
    public FeedHttp() {
        this(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), REQUEST_TIMEOUT, MAX_RESPONSE_BYTES);
    }

    FeedHttp(HttpClient client, Duration requestTimeout, int maxBytes) {
        this.client = client;
        this.requestTimeout = requestTimeout;
        this.maxBytes = maxBytes;
    }

    /**
     * GET {@code uri} and return the body as UTF-8 text.
     *
     * @throws IOException when the status is not 2xx, the body exceeds the cap, or the read times out
     */
    public String get(URI uri) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(requestTimeout)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            return client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
                    .thenApply(response -> read(uri, response))
                    .orTimeout(requestTimeout.toMillis(), TimeUnit.MILLISECONDS)
                    .join();
        } catch (CompletionException failed) {
            Throwable cause = failed.getCause() == null ? failed : failed.getCause();
            if (cause instanceof UncheckedFeedException unchecked && unchecked.getCause() instanceof IOException io) {
                throw io;
            }
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof TimeoutException) {
                throw new IOException("timed out reading " + uri, cause);
            }
            if (cause instanceof InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IOException("failed to read " + uri, cause);
        }
    }

    private String read(URI uri, HttpResponse<InputStream> response) {
        int status = response.statusCode();
        String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
        try (InputStream body = response.body()) {
            if (status < 200 || status >= 300) {
                throw new UpstreamException(status, uri, retryAfter, body == null ? "" : readSnippet(body));
            }
            if (body == null) {
                throw new IOException("empty response from " + uri);
            }
            byte[] bytes = body.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw new IOException("response from " + uri + " exceeds " + maxBytes + " bytes");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedFeedException(e);
        }
    }

    private static String readSnippet(InputStream body) throws IOException {
        byte[] bytes = body.readNBytes(ERROR_SNIPPET_BYTES + 1);
        int length = Math.min(bytes.length, ERROR_SNIPPET_BYTES);
        return new String(bytes, 0, length, StandardCharsets.UTF_8);
    }

    /** Lets {@link #read} travel through {@code thenApply} and come back out as {@link IOException}. */
    private static final class UncheckedFeedException extends RuntimeException {
        private UncheckedFeedException(IOException cause) {
            super(cause);
        }
    }
}
