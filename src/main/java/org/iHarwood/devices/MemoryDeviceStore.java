package org.iHarwood.devices;

import org.iHarwood.devices.DeviceDocs.DeviceDoc;
import org.iHarwood.devices.DeviceDocs.OwnerDoc;
import org.iHarwood.devices.DeviceDocs.PairingDoc;
import org.iHarwood.devices.DeviceDocs.SessionDoc;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Process-local store used when MongoDB is off ({@code app.history.enabled=false}).
 * It enforces the same owner-plus-card uniqueness the Mongo index enforces, so allocation
 * tests and a local run without a database follow the same rules. A restart clears it.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(name = "app.history.enabled", havingValue = "false", matchIfMissing = true)
public class MemoryDeviceStore implements DeviceStore {

    private final ConcurrentHashMap<String, OwnerDoc> owners = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, DeviceDoc> devices = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PairingDoc> pairings = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SessionDoc> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean> retiredKeys = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    @Override
    public OwnerDoc owner(String id) {
        return owners.get(id);
    }

    @Override
    public OwnerDoc ownerByHash(String keyHash) {
        synchronized (lock) {
            for (OwnerDoc owner : owners.values()) {
                if (owner.keyHash().equals(keyHash)) return owner;
            }
            return null;
        }
    }

    @Override
    public void saveOwner(OwnerDoc owner) {
        owners.put(owner.id(), owner);
    }

    @Override
    public void retireKey(String keyHash) {
        retiredKeys.put(keyHash, Boolean.TRUE);
    }

    @Override
    public boolean keyRetired(String keyHash) {
        return retiredKeys.containsKey(keyHash);
    }

    @Override
    public DeviceDoc device(String id) {
        return devices.get(id);
    }

    @Override
    public void saveDevice(DeviceDoc device) {
        devices.put(device.id(), device);
    }

    @Override
    public List<DeviceDoc> devicesOf(String ownerId) {
        synchronized (lock) {
            List<DeviceDoc> out = new ArrayList<>();
            for (DeviceDoc device : devices.values()) {
                if (ownerId.equals(device.ownerId())) out.add(device);
            }
            return List.copyOf(out);
        }
    }

    @Override
    public PairingDoc pairing(String code) {
        return pairings.get(code);
    }

    @Override
    public PairingDoc pairingByPoll(String pollTokenHash) {
        synchronized (lock) {
            for (PairingDoc pairing : pairings.values()) {
                if (pollTokenHash.equals(pairing.pollTokenHash())) return pairing;
            }
            return null;
        }
    }

    @Override
    public PairingDoc pendingForDevice(String deviceId) {
        synchronized (lock) {
            for (PairingDoc pairing : pairings.values()) {
                if (deviceId.equals(pairing.deviceId()) && PairingDoc.PENDING.equals(pairing.status())) {
                    return pairing;
                }
            }
            return null;
        }
    }

    @Override
    public void savePairing(PairingDoc pairing) {
        pairings.put(pairing.code(), pairing);
    }

    @Override
    public void deletePairing(String code) {
        pairings.remove(code);
    }

    @Override
    public void deletePendingForDevice(String deviceId) {
        synchronized (lock) {
            pairings.values().removeIf(pairing ->
                    deviceId.equals(pairing.deviceId()) && PairingDoc.PENDING.equals(pairing.status()));
        }
    }

    @Override
    public int pendingPairings() {
        synchronized (lock) {
            int n = 0;
            for (PairingDoc pairing : pairings.values()) {
                if (PairingDoc.PENDING.equals(pairing.status())) n++;
            }
            return n;
        }
    }

    @Override
    public SessionDoc session(String deviceId) {
        return sessions.get(deviceId);
    }

    @Override
    public List<SessionDoc> sessionsOf(String ownerId) {
        synchronized (lock) {
            List<SessionDoc> out = new ArrayList<>();
            for (SessionDoc session : sessions.values()) {
                if (ownerId.equals(session.ownerId())) out.add(session);
            }
            return List.copyOf(out);
        }
    }

    @Override
    public void saveSession(SessionDoc session) {
        synchronized (lock) {
            if (session.card() != null && SessionDoc.ONLINE.equals(session.state())) {
                for (SessionDoc other : sessions.values()) {
                    if (other.deviceId().equals(session.deviceId())) continue;
                    if (SessionDoc.ONLINE.equals(other.state())
                            && session.ownerId().equals(other.ownerId())
                            && session.card().equals(other.card())) {
                        throw new DuplicateCardException(session.ownerId(), session.card());
                    }
                }
            }
            sessions.put(session.deviceId(), session);
        }
    }

    @Override
    public void deleteSession(String deviceId) {
        sessions.remove(deviceId);
    }
}
