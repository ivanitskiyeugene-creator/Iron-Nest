package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.content.CableAnchorRegistry;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client-side index of placed single-block mantlets and their Sable sub-level poses. */
public final class MantletBlockRegistry {
    private MantletBlockRegistry() {}

    private record Key(ResourceKey<Level> dimension, UUID subLevelId, BlockPos pos) {}

    private static final Map<Key, MantletBlockEntity> CLIENT = new HashMap<>();

    private static Key keyOf(MantletBlockEntity be) {
        Level level = be.getLevel();
        return new Key(level.dimension(),
                CableAnchorRegistry.subLevelIdAt(level, be.getBlockPos()), be.getBlockPos());
    }

    public static void register(MantletBlockEntity be) {
        if (be.getLevel() == null || !be.getLevel().isClientSide) return;
        CLIENT.put(keyOf(be), be);
    }

    public static void unregister(MantletBlockEntity be) {
        if (be.getLevel() == null || !be.getLevel().isClientSide) return;
        CLIENT.remove(keyOf(be));
    }

    public static Collection<MantletBlockEntity> clientMantlets() {
        CLIENT.values().removeIf(be -> be == null || be.isRemoved() || be.getLevel() == null);
        return Collections.unmodifiableCollection(CLIENT.values());
    }

    /**
     * Interpolated render pose of the Sable sub-level containing this block.
     *
     * <p>The gun is a large Sable sub-level which is frequently disassembled and reassembled;
     * the block's local coordinates stay valid across those transitions, and querying the
     * companion's client grid each frame avoids holding a stale sub-level reference.
     */
    public static Pose3dc clientPoseAt(MantletBlockEntity be, float partialTick) {
        Level level = be.getLevel();
        if (level == null) return null;
        ClientSubLevel sub = Sable.HELPER.getContainingClient((Vec3i) be.getBlockPos());
        return sub == null || sub.isRemoved() ? null : sub.renderPose(partialTick);
    }
}
