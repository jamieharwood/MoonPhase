package org.iHarwood.devices;

import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceServiceTest {

    private static final String OWNER = "11111111-1111-4111-8111-111111111111";
    private static final String OTHER = "22222222-2222-4222-8222-222222222222";

    @Test
    void pairingGivesTheSecretOnceAndAnotherOwnerCannotSeeTheDisplay() {
        Fixture fixture = fixture();
        Map<String, Object> started = fixture.service.startPairing("device-aaa1", "virtual", "web", "Browser", "10.0.0.1");
        String code = (String) started.get("code");
        String poll = (String) started.get("pollToken");
        fixture.service.claim(OWNER, code, "10.0.0.8");
        Map<String, Object> status = fixture.service.pairStatus(poll);
        String secret = (String) status.get("secret");
        assertTrue(secret != null && !secret.isBlank());
        assertEquals(Boolean.TRUE, fixture.service.pairStatus(poll).get("collected"));
        String hash = fixture.store.device("device-aaa1").secretHash();
        assertNotEquals(secret, hash);
        assertTrue(DeviceSecrets.matches(secret, hash));
        assertFalse(hash.contains(secret));

        Map<String, Object> list = fixture.service.list(OWNER);
        assertEquals(1, ((java.util.List<?>) list.get("devices")).size());
        Map<String, Object> other = fixture.service.list(OTHER);
        assertEquals(0, ((java.util.List<?>) other.get("devices")).size());
        assertThrows(DeviceException.class, () -> fixture.service.revoke(OTHER, "device-aaa1"));

        Map<String, Object> session = fixture.service.openSession("device-aaa1", secret);
        assertEquals("assigned", session.get("state"));
        assertEquals("moon", session.get("card"));
        fixture.service.release("device-aaa1", secret);
        assertEquals(null, fixture.store.session("device-aaa1"));
        assertThrows(DeviceException.class, () -> fixture.service.heartbeat("device-aaa1", "wrong-secret"));
    }

    @Test
    void revokeStopsTheSecretAndRotatingTheKeyKeepsTheDisplayWorking() {
        Fixture fixture = fixture();
        String secret = pair(fixture, "device-bbb2", OWNER, "10.1.0.1");
        fixture.service.openSession("device-bbb2", secret);
        fixture.service.revoke(OWNER, "device-bbb2");
        assertThrows(DeviceException.class, () -> fixture.service.heartbeat("device-bbb2", secret));

        String again = pair(fixture, "device-ccc3", OWNER, "10.1.0.2");
        fixture.service.openSession("device-ccc3", again);
        String rotated = (String) fixture.service.rotate(OWNER).get("ownerKey");
        assertThrows(DeviceException.class, () -> fixture.service.list(OWNER));
        assertEquals(1, ((java.util.List<?>) fixture.service.list(rotated).get("devices")).size());
        assertEquals("assigned", fixture.service.heartbeat("device-ccc3", again).get("state"));
    }

    @Test
    void virtualDisplaysAndPairingAttemptsAreCapped() {
        AppProperties properties = new AppProperties();
        properties.getDevices().setMaxPerOwner(4);
        properties.getDevices().setMaxVirtualPerOwner(1);
        properties.getDevices().setPairStartsPerIp(1);
        properties.getDevices().setClaimAttempts(8);
        properties.getDevices().setVirtualIdleDays(30);
        Fixture fixture = fixture(properties, new MutableClock(Instant.parse("2026-06-01T00:00:00Z")));
        pair(fixture, "device-virt1", OWNER, "10.2.0.1");
        DeviceException capped = assertThrows(DeviceException.class,
                () -> claimStarted(fixture, "device-virt2", OWNER, "10.2.0.2"));
        assertEquals("too_many_virtual", capped.getMessage());

        assertThrows(DeviceException.class, () -> fixture.service.startPairing("device-virt3", "virtual", "web", "Browser", "10.2.0.1"));
    }

    @Test
    void aVirtualDisplayIdleForThirtyDaysIsDroppedAndNoLongerCounts() {
        AppProperties properties = new AppProperties();
        properties.getDevices().setVirtualIdleDays(30);
        MutableClock clock = new MutableClock(Instant.parse("2026-06-01T00:00:00Z"));
        Fixture fixture = fixture(properties, clock);
        pair(fixture, "device-old01", OWNER, "10.3.0.1");
        fixture.store.saveDevice(fixture.store.device("device-old01").seen(clock.instant().minus(Duration.ofDays(31))));
        pair(fixture, "device-new02", OWNER, "10.3.0.2");
        assertEquals(null, fixture.store.device("device-old01").secretHash());
        assertEquals(1, ((java.util.List<?>) fixture.service.list(OWNER).get("devices")).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void unpinOnTheDevicesPageThenNextLeavesTheMoonCard() throws Exception {
        Fixture fixture = fixture();
        String secret = pair(fixture, "device-pin01", OWNER, "10.5.0.1");
        fixture.service.openSession("device-pin01", secret);
        fixture.service.pin(OWNER, "device-pin01", "moon");
        Map<String, Object> held = fixture.service.actForOwner(OWNER, "device-pin01", "next");
        assertEquals("moon", held.get("card"));
        assertEquals("pinned", held.get("note"));

        var controller = new DeviceController(fixture.service, JsonMapper.shared());
        var request = new MockHttpServletRequest("PATCH", "/api/devices/device-pin01");
        request.addHeader("Authorization", "Bearer " + OWNER);
        Map<String, Object> body = JsonMapper.shared().readValue("{\"pinnedCard\":null}", Map.class);
        assertTrue(body.containsKey("pinnedCard"));
        assertEquals(null, body.get("pinnedCard"));
        Map<String, Object> unpinned = controller.patch("device-pin01", body, request).getBody();
        assertEquals(null, unpinned.get("pinnedCard"));

        Map<String, Object> moved = fixture.service.actForOwner(OWNER, "device-pin01", "next");
        assertEquals("tides", moved.get("card"));
        assertEquals(Boolean.FALSE, moved.get("pinned"));
        assertEquals(null, moved.get("note"));
    }

    @Test
    void releaseAcceptsTheSecretFromTheBodyTheWaySendBeaconSendsIt() throws Exception {
        Fixture fixture = fixture();
        String secret = pair(fixture, "device-body1", OWNER, "10.4.0.1");
        fixture.service.openSession("device-body1", secret);
        var controller = new DeviceController(fixture.service, tools.jackson.databind.json.JsonMapper.shared());
        var request = new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/devices/session/release");
        request.setContent(("{\"deviceId\":\"device-body1\",\"secret\":\"" + secret + "\"}").getBytes());
        var response = controller.release(request);
        assertEquals(204, response.getStatusCode().value());
        assertEquals(null, fixture.store.session("device-body1"));
    }

    private static String pair(Fixture fixture, String deviceId, String owner, String ip) {
        return claimStarted(fixture, deviceId, owner, ip);
    }

    private static String claimStarted(Fixture fixture, String deviceId, String owner, String ip) {
        Map<String, Object> started = fixture.service.startPairing(deviceId, "virtual", "web", "Browser", ip);
        fixture.service.claim(owner, (String) started.get("code"), ip + ".claim");
        return (String) fixture.service.pairStatus((String) started.get("pollToken")).get("secret");
    }

    private static Fixture fixture() {
        return fixture(new AppProperties(), new MutableClock(Instant.parse("2026-06-01T00:00:00Z")));
    }

    private static Fixture fixture(AppProperties properties, MutableClock clock) {
        MemoryDeviceStore store = new MemoryDeviceStore();
        CardAllocator allocator = new CardAllocator(store, clock, CardAllocator.POOL);
        MicroCardBuilder cards = new MicroCardBuilder(clock);
        DeviceService service = new DeviceService(store, allocator, cards, clock, properties.getDevices());
        return new Fixture(store, service);
    }

    private record Fixture(MemoryDeviceStore store, DeviceService service) {}

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
