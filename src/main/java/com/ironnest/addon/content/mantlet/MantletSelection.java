package com.ironnest.addon.content.mantlet;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player first-contour selection while building a mantlet from Mantlet Frame blocks.
 * Mirrored to the client so the selected frame blocks can be highlighted in-world.
 */
public class MantletSelection {

    private static final Map<UUID, MantletSelection> SELECTIONS = new HashMap<>();

    private List<BlockPos> turretBlocks = new ArrayList<>();
    private UUID turretSubLevelId;

    public static MantletSelection get(Player player) {
        return SELECTIONS.computeIfAbsent(player.getUUID(), id -> new MantletSelection());
    }

    public static void clear(Player player) { SELECTIONS.remove(player.getUUID()); }
    public static void clearAll() { SELECTIONS.clear(); }

    public boolean isEmpty() { return turretBlocks.isEmpty(); }
    public List<BlockPos> turretBlocks() { return turretBlocks; }
    public UUID turretSubLevelId() { return turretSubLevelId; }

    public void setTurret(List<BlockPos> blocks, UUID subLevelId) {
        turretBlocks = new ArrayList<>(blocks);
        turretSubLevelId = subLevelId;
    }

    public void reset() {
        turretBlocks = new ArrayList<>();
        turretSubLevelId = null;
    }

    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(turretSubLevelId != null);
        if (turretSubLevelId != null) buf.writeUUID(turretSubLevelId);
        buf.writeVarInt(turretBlocks.size());
        for (BlockPos p : turretBlocks) buf.writeLong(p.asLong());
    }

    public static MantletSelection read(RegistryFriendlyByteBuf buf) {
        MantletSelection s = new MantletSelection();
        if (buf.readBoolean()) s.turretSubLevelId = buf.readUUID();
        int count = Math.min(buf.readVarInt(), MantletContour.MAX_BLOCKS);
        for (int i = 0; i < count; i++) s.turretBlocks.add(BlockPos.of(buf.readLong()));
        return s;
    }
}
