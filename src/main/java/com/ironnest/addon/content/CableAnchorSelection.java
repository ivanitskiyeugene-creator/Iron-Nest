package com.ironnest.addon.content;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Server-side "first anchor clicked" state per player. */
public final class CableAnchorSelection {
    private static final long TIMEOUT_MS = 60_000L;

    public record Pending(ResourceKey<Level> dimension, UUID subLevelId, BlockPos pos, long createdAt) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private CableAnchorSelection() {}

    public static void init() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CableAnchorSelection::onServerTick);
    }

    @SubscribeEvent
    private static void onServerTick(ServerTickEvent.Post event) {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Pending>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue().createdAt() > TIMEOUT_MS) {
                it.remove();
            }
        }
    }

    public static Pending get(UUID playerId) {
        Pending pending = PENDING.get(playerId);
        if (pending != null && System.currentTimeMillis() - pending.createdAt() > TIMEOUT_MS) {
            PENDING.remove(playerId);
            return null;
        }
        return pending;
    }

    public static void set(UUID playerId, ResourceKey<Level> dimension, UUID subLevelId, BlockPos pos) {
        PENDING.put(playerId, new Pending(dimension, subLevelId, pos, System.currentTimeMillis()));
    }

    public static void clear(UUID playerId) {
        PENDING.remove(playerId);
    }
}
