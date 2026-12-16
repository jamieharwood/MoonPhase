package org.iHarwood.devices;

import org.iHarwood.devices.DeviceDocs.DeviceDoc;
import org.iHarwood.devices.DeviceDocs.OwnerDoc;
import org.iHarwood.devices.DeviceDocs.PairingDoc;
import org.iHarwood.devices.DeviceDocs.SessionDoc;

import java.util.List;

/**
 * Owners, displays, pairings and sessions. {@link #saveSession} rejects a second online
 * session for the same owner and card.
 */
public interface DeviceStore {

    OwnerDoc owner(String id);

    OwnerDoc ownerByHash(String keyHash);

    void saveOwner(OwnerDoc owner);

    /** A key hash that was replaced by rotation. It must not open a new owner. */
    void retireKey(String keyHash);

    boolean keyRetired(String keyHash);

    DeviceDoc device(String id);

    void saveDevice(DeviceDoc device);

    List<DeviceDoc> devicesOf(String ownerId);

    PairingDoc pairing(String code);

    PairingDoc pairingByPoll(String pollTokenHash);

    PairingDoc pendingForDevice(String deviceId);

    void savePairing(PairingDoc pairing);

    void deletePairing(String code);

    void deletePendingForDevice(String deviceId);

    int pendingPairings();

    SessionDoc session(String deviceId);

    List<SessionDoc> sessionsOf(String ownerId);

    /**
     * Insert or replace the session. Throws {@link DuplicateCardException} when another
     * online session for this owner already holds a non-null {@code card}.
     */
    void saveSession(SessionDoc session);

    void deleteSession(String deviceId);
}
