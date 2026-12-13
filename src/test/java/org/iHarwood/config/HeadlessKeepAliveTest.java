package org.iHarwood.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Headless mode ({@code SPRING_MAIN_WEB-APPLICATION-TYPE=none}) has no Tomcat threads, and the
 * virtual-thread scheduler's threads are daemons, so without {@code spring.main.keep-alive} the
 * JVM exits after the start-up update and the cron never runs.
 */
class HeadlessKeepAliveTest {

    @Test
    void theApplicationStaysRunningWithoutAWebServer() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("application.properties")) {
            assertNotNull(in, "application.properties");
            properties.load(in);
        }
        assertEquals("true", properties.getProperty("spring.main.keep-alive"),
                "headless mode exits after start-up without spring.main.keep-alive=true");
        assertEquals("true", properties.getProperty("spring.threads.virtual.enabled"),
                "the keep-alive is needed because the scheduler runs on virtual (daemon) threads");
    }
}
