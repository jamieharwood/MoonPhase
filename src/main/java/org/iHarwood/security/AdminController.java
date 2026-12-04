package org.iHarwood.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** For the dashboard's Advanced menu: whether a key is set up, and checking one. */
@RestController
@ConditionalOnWebApplication
public class AdminController {

    private final AdminKeyStore keys;

    public AdminController(AdminKeyStore keys) {
        this.keys = keys;
    }

    /** {@code {"configured": true|false}}: whether the Advanced actions can be unlocked at all. */
    @GetMapping("/api/admin/status")
    public Map<String, Object> status() {
        return Map.of("configured", keys.isConfigured());
    }

    /** 204 when the bearer key is right; {@link AdminAuthFilter} answers 401 or 403 otherwise. */
    @PostMapping("/api/admin/verify")
    public ResponseEntity<Void> verify() {
        return ResponseEntity.noContent().build();
    }
}
