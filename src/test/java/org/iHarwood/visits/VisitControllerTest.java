package org.iHarwood.visits;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VisitControllerTest {

    @Test
    void theNeutralPathAndTheOldOneBothRecordVisits() throws Exception {
        PostMapping mapping = VisitController.class.getMethod("visit", String.class,
                jakarta.servlet.http.HttpServletRequest.class).getAnnotation(PostMapping.class);
        assertEquals(List.of("/api/hello", "/api/visit"), List.of(mapping.value()));
        assertFalse(mapping.value()[0].matches("(?i).*(visit|track|analytic|collect|beacon|stat|event|pageview).*"),
                "the page's path must not look like analytics to blockers");
    }

    @Test
    void aVisitIsAnswered204AndAMalformedBodyStillCounts() {
        VisitProperties properties = new VisitProperties();
        VisitController controller = new VisitController(properties, new LokiShipper(properties, JsonMapper.shared()),
                JsonMapper.shared());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/hello");
        request.addHeader("User-Agent", "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0");
        assertEquals(204, controller.visit("{not json", request).getStatusCode().value());
        assertEquals(204, controller.visit(null, request).getStatusCode().value());
    }
}
