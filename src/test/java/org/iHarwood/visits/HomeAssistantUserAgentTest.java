package org.iHarwood.visits;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class HomeAssistantUserAgentTest {

    private static final String INTEGRATION = "OrbitlyHomeAssistant/1.4.2 (+https://getorbitly.app)";

    @Test
    void theIntegrationUserAgentYieldsItsVersion() {
        HomeAssistantUserAgent.Parsed parsed = HomeAssistantUserAgent.parse(INTEGRATION);
        assertEquals("1.4.2", parsed.version());
    }

    @Test
    void aBareVersionAndALocalBuildAreKept() {
        assertEquals("0.9.0", HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/0.9.0").version());
        assertEquals("1.2.0+local1", HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/1.2.0+local1 ").version());
        assertEquals("1.8.0b9.post2", HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/1.8.0b9.post2").version());
    }

    @Test
    void otherUserAgentsAreNotHomeAssistant() {
        assertNull(HomeAssistantUserAgent.parse(null));
        assertNull(HomeAssistantUserAgent.parse(""));
        assertNull(HomeAssistantUserAgent.parse("   "));
        assertNull(HomeAssistantUserAgent.parse("Mozilla/5.0 OrbitlyHomeAssistant/1.0"));
        assertNull(HomeAssistantUserAgent.parse("orbitlyhomeassistant/1.0"));
        assertNull(HomeAssistantUserAgent.parse("OrbitlyHomeAssistant"));
    }

    @Test
    void anUnsafeOrMissingVersionIsUnknownAndTheRawTokenIsDropped() {
        String huge = "OrbitlyHomeAssistant/" + "a".repeat(80) + " (+https://getorbitly.app)";
        assertEquals("unknown", HomeAssistantUserAgent.parse(huge).version());
        assertEquals("unknown", HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/<script>").version());
        assertEquals("unknown", HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/").version());
        assertEquals("unknown", HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/ 1.0").version());
        HomeAssistantUserAgent.Parsed parsed = HomeAssistantUserAgent.parse("OrbitlyHomeAssistant/<script>alert(1)");
        assertEquals("unknown", parsed.version());
        assertFalse(parsed.toString().contains("script"));
        assertFalse(parsed.toString().contains("alert"));
    }
}
