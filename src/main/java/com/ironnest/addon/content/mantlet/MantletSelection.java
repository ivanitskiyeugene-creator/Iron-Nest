package com.ironnest.addon.content.mantlet;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player 6 + 6 point selection state while holding the mantlet riveter.
 */
public class MantletSelection {

    public enum Stage {
        TURRET, BARREL
    }

    private static final Map<UUID, MantletSelection> SELECTIONS = new HashMap<>();

    private Stage stage = Stage.TURRET;
    private final MantletPoint[] turret = new MantletPoint[MantletLink.POINT_COUNT];
    private final MantletPoint[] barrel = new MantletPoint[MantletLink.POINT_COUNT];
    private int nextIndex = 0;

    public static MantletSelection get(Player player) {
        return SELECTIONS.computeIfAbsent(player.getUUID(), id -> new MantletSelection());
    }

    public static void clear(Player player) {
        SELECTIONS.remove(player.getUUID());
    }

    public static void clearAll() {
        SELECTIONS.clear();
    }

    public Stage stage() {
        return stage;
    }

    public int nextIndex() {
        return nextIndex;
    }

    public MantletPoint[] currentPoints() {
        return stage == Stage.TURRET ? turret : barrel;
    }

    public MantletPoint[] turretPoints() {
        return turret;
    }

    public MantletPoint[] barrelPoints() {
        return barrel;
    }

    public boolean isComplete() {
        for (MantletPoint p : turret) if (p == null) return false;
        for (MantletPoint p : barrel) if (p == null) return false;
        return true;
    }

    public void reset() {
        stage = Stage.TURRET;
        nextIndex = 0;
        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            turret[i] = null;
            barrel[i] = null;
        }
    }

    /**
     * Snap a face normal to 0 / +/-45 degrees around the vertical axis (Copycats+ / FramedBlocks
     * bevels). Other orientations keep their natural 0 degree flange tilt.
     */
    public static float bevelFromNormal(Vec3 normal) {
        double horizontal = Math.hypot(normal.x(), normal.z());
        double vertical = Math.abs(normal.y());
        if (horizontal > 1.0E-3 && vertical > 1.0E-3 && Math.abs(horizontal - vertical) < 0.35) {
            return 45.0F;
        }
        return 0.0F;
    }

    public boolean addPoint(Player player, java.util.UUID subLevelId, Vec3 localPos, Vec3 localNormal) {
        Vec3 normal = localNormal.lengthSqr() < 1.0E-8 ? new Vec3(0, 1, 0) : localNormal.normalize();
        MantletPoint point = new MantletPoint(localPos, normal, bevelFromNormal(normal), subLevelId);
        currentPoints()[nextIndex] = point;
        int index = nextIndex + 1;
        nextIndex++;
        if (!player.level().isClientSide) {
            if (nextIndex == MantletLink.POINT_COUNT) {
                if (stage == Stage.TURRET) {
                    player.displayClientMessage(Component.translatable("chat.ironnest_addon.mantlet.barrel", index)
                            .withStyle(ChatFormatting.GOLD), false);
                } else {
                    player.displayClientMessage(Component.translatable("chat.ironnest_addon.mantlet.complete")
                            .withStyle(ChatFormatting.GREEN), false);
                }
            } else {
                player.displayClientMessage(Component.translatable(
                        stage == Stage.TURRET ? "chat.ironnest_addon.mantlet.turret" : "chat.ironnest_addon.mantlet.barrel",
                        index).withStyle(ChatFormatting.AQUA), false);
            }
        }
        if (nextIndex == MantletLink.POINT_COUNT && stage == Stage.TURRET) {
            stage = Stage.BARREL;
            nextIndex = 0;
        }
        return isComplete();
    }

    public MantletLink buildLink() {
        if (!isComplete()) return null;
        MantletLink link = new MantletLink(UUID.randomUUID());
        for (MantletPoint p : turret) link.addTurretPoint(p);
        for (MantletPoint p : barrel) link.addBarrelPoint(p);
        return link;
    }
}
