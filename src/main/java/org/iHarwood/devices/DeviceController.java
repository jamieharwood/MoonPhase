package org.iHarwood.devices;

import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Pairing and sessions for displays. Owner keys and device secrets travel in headers,
 * except {@code POST /api/devices/session/release}, which reads them from the body so a
 * page can send it with {@code navigator.sendBeacon}.
 */
@RestController
@ConditionalOnWebApplication
public class DeviceController {

    private final DeviceService devices;
    private final JsonMapper json;

    public DeviceController(DeviceService devices, JsonMapper json) {
        this.devices = devices;
        this.json = json;
    }

    @PostMapping(value = "/api/devices/pair/start", produces = "application/json")
    public ResponseEntity<Map<String, Object>> start(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        return ok(devices.startPairing(text(body, "deviceId"), text(body, "model"), text(body, "firmware"),
                text(body, "name"), clientIp(request)));
    }

    @GetMapping(value = "/api/devices/pair/status", produces = "application/json")
    public ResponseEntity<Map<String, Object>> status(HttpServletRequest request) {
        return ok(devices.pairStatus(pairToken(request)));
    }

    @PostMapping(value = "/api/devices/pair/claim", produces = "application/json")
    public ResponseEntity<Map<String, Object>> claim(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        return ok(devices.claim(ownerKey(request), text(body, "code"), clientIp(request)));
    }

    @PostMapping(value = "/api/devices/session", produces = "application/json")
    public ResponseEntity<Map<String, Object>> session(HttpServletRequest request) {
        Credential credential = deviceCredential(request);
        return ok(devices.openSession(credential.deviceId(), credential.secret()));
    }

    @PostMapping(value = "/api/devices/session/heartbeat", produces = "application/json")
    public ResponseEntity<Map<String, Object>> heartbeat(HttpServletRequest request) {
        Credential credential = deviceCredential(request);
        return ok(devices.heartbeat(credential.deviceId(), credential.secret()));
    }

    @DeleteMapping("/api/devices/session")
    public ResponseEntity<Void> deleteSession(HttpServletRequest request) {
        Credential credential = deviceCredential(request);
        devices.release(credential.deviceId(), credential.secret());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * Ends the session. The secret is in the body because {@code sendBeacon} cannot set headers.
     * A {@code Device} authorization header is also accepted.
     */
    @PostMapping("/api/devices/session/release")
    public ResponseEntity<Void> release(HttpServletRequest request) throws IOException {
        String body = new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Credential credential = credentialFrom(request, body);
        devices.release(credential.deviceId(), credential.secret());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(value = "/api/devices/session/card", produces = "application/json")
    public ResponseEntity<Map<String, Object>> sessionCard(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        Credential credential = deviceCredential(request);
        return ok(devices.actForDevice(credential.deviceId(), credential.secret(), text(body, "action")));
    }

    @GetMapping(value = "/api/devices", produces = "application/json")
    public ResponseEntity<Map<String, Object>> list(HttpServletRequest request) {
        return ok(devices.list(ownerKey(request)));
    }

    @PatchMapping(value = "/api/devices/{id}", produces = "application/json")
    public ResponseEntity<Map<String, Object>> patch(@PathVariable("id") String id, @RequestBody Map<String, Object> body,
                                                     HttpServletRequest request) {
        String key = ownerKey(request);
        Map<String, Object> view = null;
        if (body.containsKey("name")) view = devices.rename(key, id, text(body, "name"));
        if (body.containsKey("pinnedCard")) {
            Object card = body.get("pinnedCard");
            view = devices.pin(key, id, card == null ? null : String.valueOf(card));
        }
        if (view == null) throw new DeviceException(400, "invalid_request");
        return ok(view);
    }

    @PostMapping(value = "/api/devices/{id}/card", produces = "application/json")
    public ResponseEntity<Map<String, Object>> ownerCard(@PathVariable("id") String id, @RequestBody Map<String, Object> body,
                                                         HttpServletRequest request) {
        return ok(devices.actForOwner(ownerKey(request), id, text(body, "action")));
    }

    @DeleteMapping("/api/devices/{id}")
    public ResponseEntity<Void> revoke(@PathVariable("id") String id, HttpServletRequest request) {
        devices.revoke(ownerKey(request), id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(value = "/api/devices/owner/rotate", produces = "application/json")
    public ResponseEntity<Map<String, Object>> rotate(HttpServletRequest request) {
        return ok(devices.rotate(ownerKey(request)));
    }

    @GetMapping(value = "/api/devices/firmware", produces = "application/json")
    public ResponseEntity<Map<String, Object>> firmware(HttpServletRequest request) {
        Credential credential = deviceCredential(request);
        return ok(devices.firmware(credential.deviceId(), credential.secret()));
    }

    private ResponseEntity<Map<String, Object>> ok(Map<String, Object> body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private Credential credentialFrom(HttpServletRequest request, String body) {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Device ", 0, 7)) {
            return deviceCredential(request);
        }
        if (body == null || body.isBlank()) throw new DeviceException(401, "unknown_device");
        try {
            Map<?, ?> jsonBody = json.readValue(body, Map.class);
            Object deviceId = jsonBody.get("deviceId");
            Object secret = jsonBody.get("secret");
            return new Credential(deviceId == null ? null : String.valueOf(deviceId),
                    secret == null ? null : String.valueOf(secret));
        } catch (RuntimeException e) {
            throw new DeviceException(400, "invalid_request");
        }
    }

    static Credential deviceCredential(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Device ", 0, 7)) {
            throw new DeviceException(401, "unknown_device");
        }
        String rest = header.substring(7).trim();
        int space = rest.indexOf(' ');
        if (space <= 0 || space == rest.length() - 1) throw new DeviceException(401, "unknown_device");
        return new Credential(rest.substring(0, space), rest.substring(space + 1).trim());
    }

    static String ownerKey(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new DeviceException(401, "invalid_key");
        }
        return header.substring(7).trim();
    }

    private static String pairToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Pair ", 0, 5)) {
            throw new DeviceException(401, "unknown_device");
        }
        return header.substring(5).trim();
    }

    static String clientIp(HttpServletRequest request) {
        String connecting = request.getHeader("CF-Connecting-IP");
        if (connecting != null && !connecting.isBlank()) return connecting.trim();
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null) return null;
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    record Credential(String deviceId, String secret) {}
}
