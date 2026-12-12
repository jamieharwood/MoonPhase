package org.iHarwood;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Search engines and link previews should see https://getorbitly.app/ as the only public page.
 * The running app serves robots.txt and sitemap.xml, and /mcp is not listed for crawling.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "awtrix.hostname=http://127.0.0.1:9",
        "spring.ai.mcp.server.enabled=false",
        "app.visits.enabled=false",
        "server.compression.enabled=false",
        "spring.main.banner-mode=off"
})
class CanonicalSiteFilesTest {

    private static final String CANONICAL = "https://getorbitly.app/";
    private static final String DESCRIPTION = "Orbitly is a free, ad-free night sky dashboard: "
            + "moon phase, ISS position, aurora Kp, sky events and people in space, updated almost live.";

    @LocalServerPort
    private int port;

    /** Skip the start-up fetch of live feeds; these tests only read static files. */
    @MockitoBean
    private Main main;

    @Test
    void robotsAllowsEverythingAndPointsAtTheSitemap() throws Exception {
        HttpResponse<String> response = get("/robots.txt");
        assertEquals(200, response.statusCode());
        assertTrue(contentType(response).startsWith("text/plain"), contentType(response));
        String body = response.body();
        assertTrue(body.contains("User-agent: *"), body);
        assertTrue(body.contains("Allow: /"), body);
        assertFalse(body.contains("Disallow"), body);
        assertTrue(body.contains("Sitemap: https://getorbitly.app/sitemap.xml"), body);
    }

    @Test
    void sitemapListsOnlyTheHomePage() throws Exception {
        HttpResponse<String> response = get("/sitemap.xml");
        assertEquals(200, response.statusCode());
        assertTrue(contentType(response).contains("xml"), contentType(response));
        String body = response.body();
        assertTrue(body.contains("<loc>" + CANONICAL + "</loc>"), body);
        assertFalse(body.toLowerCase().contains("mcp"), body);
        assertEquals(1, body.split("<loc>", -1).length - 1, body);
    }

    @Test
    void homePageDeclaresCanonicalOpenGraphAndTwitterTags() throws Exception {
        for (String path : new String[]{"/", "/index.html"}) {
            HttpResponse<String> response = get(path);
            assertEquals(200, response.statusCode(), path);
            assertTrue(contentType(response).startsWith("text/html"), path + " " + contentType(response));
            String body = response.body();
            assertTrue(body.contains("<title>Orbitly — almost live</title>"), path);
            assertTrue(body.contains("<meta name=\"description\" content=\"" + DESCRIPTION + "\">"), path);
            assertTrue(body.contains("<link rel=\"canonical\" href=\"" + CANONICAL + "\">"), path);
            assertTrue(body.contains("<meta property=\"og:title\" content=\"Orbitly — almost live\">"), path);
            assertTrue(body.contains("<meta property=\"og:description\" content=\"" + DESCRIPTION + "\">"), path);
            assertTrue(body.contains("<meta property=\"og:url\" content=\"" + CANONICAL + "\">"), path);
            assertTrue(body.contains("<meta property=\"og:type\" content=\"website\">"), path);
            assertTrue(body.contains("<meta property=\"og:site_name\" content=\"Orbitly\">"), path);
            assertTrue(body.contains("<meta property=\"og:image\" content=\"https://getorbitly.app/icon-512.png\">"), path);
            assertTrue(body.contains("<meta name=\"twitter:card\" content=\"summary\">"), path);
            assertTrue(body.contains("<meta name=\"twitter:title\" content=\"Orbitly — almost live\">"), path);
            assertTrue(body.contains("<meta name=\"twitter:description\" content=\"" + DESCRIPTION + "\">"), path);
            assertTrue(body.contains("<meta name=\"twitter:image\" content=\"https://getorbitly.app/icon-512.png\">"), path);
            assertFalse(body.contains("Moonphase"), path);
            assertFalse(body.contains("Live Dashboard"), path);
            assertFalse(body.contains("Almost Live"), path);
            assertFalse(body.toLowerCase().contains("real-time"), path);
        }
    }

    @Test
    void manifestUsesAlmostLiveWording() throws Exception {
        HttpResponse<String> response = get("/manifest.json");
        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"name\": \"Orbitly\""), body);
        assertTrue(body.contains("almost live"), body);
        assertFalse(body.contains("Live astronomical"), body);
        assertFalse(body.contains("Moonphase"), body);
        assertFalse(body.toLowerCase().contains("real-time"), body);
    }

    @Test
    void openGraphImageExists() throws Exception {
        HttpResponse<String> response = get("/icon-512.png");
        assertEquals(200, response.statusCode());
        assertTrue(contentType(response).startsWith("image/png"), contentType(response));
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept-Encoding", "identity")
                .GET()
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String contentType(HttpResponse<?> response) {
        return response.headers().firstValue("content-type").orElse("");
    }
}
