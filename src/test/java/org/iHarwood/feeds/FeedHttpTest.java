package org.iHarwood.feeds;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeedHttpTest {

    @Test
    void requestsSendTheOrbitlyUserAgentAndRejectOversizedBodies() throws Exception {
        AtomicReference<String> userAgent = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> {
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            byte[] body = "{\"kp\":4.7}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/big", exchange -> {
            byte[] body = "x".repeat(64).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            FeedHttp http = new FeedHttp(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                    Duration.ofSeconds(5), 32);
            assertEquals("{\"kp\":4.7}", http.get(URI.create("http://127.0.0.1:" + port + "/ok")));
            assertEquals(FeedHttp.USER_AGENT, userAgent.get());
            IOException tooBig = assertThrows(IOException.class,
                    () -> http.get(URI.create("http://127.0.0.1:" + port + "/big")));
            assertTrue(tooBig.getMessage().contains("exceeds"));
            IOException status = assertThrows(IOException.class,
                    () -> http.get(URI.create("http://127.0.0.1:" + port + "/missing")));
            assertTrue(status.getMessage().contains("503"));
        } finally {
            server.stop(0);
        }
    }
}
