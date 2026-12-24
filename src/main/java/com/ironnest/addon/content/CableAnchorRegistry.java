package com.ironnest.addon.content;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Indexes loaded cable anchors by (dimension, Sable sub-level, block position).
 *
 * <p>Sable moves sub-levels by changing their pose, while block entities inside a
 * sub-level keep stable positions in the sub-level's coordinate grid. Two anchors
 * may only be linked when they share the same dimension AND the same Sable
 * sub-level id (both {@code null} means the ordinary world).
 */
public final class CableAnchorRegistry {
    private CableAnchorRegistry() {}

    public record AnchorKey(ResourceKey<Level> dimension, UUID subLevelId, BlockPos pos) {}

    private static final Map<AnchorKey, CableAnchorBlockEntity> SERVER = new HashMap<>();
    private static final Map<AnchorKey, CableAnchorBlockEntity> CLIENT = new HashMap<>();

    private static Map<AnchorKey, CableAnchorBlockEntity> map(boolean clientSide) {
        return clientSide ? CLIENT : SERVER;
    }

    /** Sub-level id owning {@code pos}, or {@code null} for the ordinary world. */
    public static UUID subLevelIdAt(Level level, BlockPos pos) {
        if (level == null) return null;
        SubLevel containing = level.isClientSide
                ? Sable.HELPER.getContainingClient((Vec3i) pos)
                : Sable.HELPER.getContaining(level, (Vec3i) pos);
        return containing == null || containing.isRemoved() ? null : containing.getUniqueId();
    }

    /**
     * Interpolated client pose of the Sable sub-level owning {@code be}, or null in the world.
     * Works for both assembled and disassembled sub-levels via Sable's companion API.
     */
    public static Pose3dc clientPoseAt(CableAnchorBlockEntity be, float partialTick) {
        Level level = be.getLevel();
        if (level == null) return null;
        ClientSubLevel sub = Sable.HELPER.getContainingClient((Vec3i) be.getBlockPos());
        return sub == null || sub.isRemoved() ? null : sub.renderPose(partialTick);
    }

    public static AnchorKey keyOf(CableAnchorBlockEntity be) {
        Level level = be.getLevel();
        return new AnchorKey(level.dimension(), subLevelIdAt(level, be.getBlockPos()), be.getBlockPos());
    }

    public static void register(CableAnchorBlockEntity be) {
        if (be.getLevel() == null) return;
        map(be.getLevel().isClientSide).put(keyOf(be), be);
    }

    public static void unregister(CableAnchorBlockEntity be) {
        if (be.getLevel() == null) return;
        map(be.getLevel().isClientSide).remove(keyOf(be));
    }

    public static CableAnchorBlockEntity find(Level level, UUID subLevelId, BlockPos pos) {
        if (level == null) return null;
        return map(level.isClientSide).get(new AnchorKey(level.dimension(), subLevelId, pos));
    }

    /** Client-side anchors used by the cable renderer (always iterated in stable order). */
    public static Collection<CableAnchorBlockEntity> clientAnchors() {
        CLIENT.values().removeIf(be -> be == null || be.isRemoved() || be.getLevel() == null);
        return Collections.unmodifiableCollection(CLIENT.values());
    }

    public static void clearClient() {
        CLIENT.clear();
    }
}
