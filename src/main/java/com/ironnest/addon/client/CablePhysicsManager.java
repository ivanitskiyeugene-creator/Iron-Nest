package com.ironnest.addon.client;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One shared Verlet chain per cable bundle (identified by the common link UUID). */
public final class CablePhysicsManager {
    private static final Map<UUID, CableBundlePhysics> BUNDLES = new HashMap<>();

    private CablePhysicsManager() {}

    public static CableBundlePhysics get(UUID linkId) {
        return BUNDLES.computeIfAbsent(linkId, id -> new CableBundlePhysics());
    }

    public static void prune(Set<UUID> activeLinks) {
        BUNDLES.keySet().retainAll(activeLinks);
    }
}
