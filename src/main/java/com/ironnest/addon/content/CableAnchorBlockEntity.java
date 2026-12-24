package com.ironnest.addon.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.UUID;

/**
 * One end of a bundled power cable.
 *
 * <p>Two anchors in the same dimension and the same Sable sub-level (or both in
 * the ordinary world) can be linked by right-clicking them in sequence.
 * Right-clicking an already linked anchor grows the bundle from 1 up to 5 cores;
 * sneaking while right-clicking reduces it back down.
 */
public class CableAnchorBlockEntity extends BlockEntity {
    public static final int MAX_CABLES = 5;
    public static final int MAX_LINK_DISTANCE = 48;

    private static final String TAG_LINK_ID = "LinkId";
    private static final String TAG_OTHER_POS = "OtherPos";
    private static final String TAG_COUNT = "CableCount";
    private static final String TAG_SUB_LEVEL = "LinkSubLevelId";

    private UUID linkId;
    private BlockPos otherPos;
    private UUID linkSubLevelId;
    private int cableCount; // 0 = unlinked, 1..5 = number of cores in the bundle

    public CableAnchorBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModContent.CABLE_ANCHOR_BE.get(), pos, blockState);
    }

    public UUID getLinkId() { return linkId; }
    public BlockPos getOtherPos() { return otherPos; }
    public UUID getLinkSubLevelId() { return linkSubLevelId; }
    public int getCableCount() { return cableCount; }
    public boolean isLinked() { return linkId != null && cableCount > 0; }

    @Override
    public void onLoad() {
        super.onLoad();
        CableAnchorRegistry.register(this);
    }

    @Override
    public void setRemoved() {
        if (this.level != null && !this.level.isClientSide && this.linkId != null) {
            unlinkPartner();
        }
        CableAnchorRegistry.unregister(this);
        super.setRemoved();
    }

    /** True when this anchor is the canonical owner used to render the shared bundle. */
    public boolean isRenderOwner() {
        return isLinked() && otherPos != null && worldPosition.compareTo(otherPos) < 0;
    }

    public InteractionResult onRightClick(Player player) {
        if (level == null || level.isClientSide) return InteractionResult.SUCCESS;

        UUID ownSubLevel = CableAnchorRegistry.subLevelIdAt(level, worldPosition);
        CableAnchorSelection.Pending pending = CableAnchorSelection.get(player.getUUID());

        if (pending != null) {
            if (pending.pos().equals(worldPosition)
                    && pending.dimension().equals(level.dimension())
                    && Objects.equals(pending.subLevelId(), ownSubLevel)) {
                CableAnchorSelection.clear(player.getUUID());
                message(player, "chat.ironnest_addon.selection_cancelled");
                feedback();
                return InteractionResult.SUCCESS;
            }

            boolean samePlace = pending.dimension().equals(level.dimension())
                    && Objects.equals(pending.subLevelId(), ownSubLevel);
            boolean closeEnough = pending.pos().distSqr(worldPosition) <= (long) MAX_LINK_DISTANCE * MAX_LINK_DISTANCE;
            CableAnchorBlockEntity first = CableAnchorRegistry.find(level, pending.subLevelId(), pending.pos());

            if (!samePlace || !closeEnough || !(first instanceof CableAnchorBlockEntity)) {
                CableAnchorSelection.clear(player.getUUID());
                message(player, "chat.ironnest_addon.must_share_sublevel");
                // Start a fresh selection from the anchor the player has just clicked.
                CableAnchorSelection.set(player.getUUID(), level.dimension(), ownSubLevel, worldPosition);
                message(player, "chat.ironnest_addon.first_anchor");
                feedback();
                return InteractionResult.SUCCESS;
            }

            unlinkIfLinked();
            first.unlinkIfLinked();

            UUID newLink = UUID.randomUUID();
            this.linkId = newLink;
            this.otherPos = first.worldPosition;
            this.linkSubLevelId = ownSubLevel;
            this.cableCount = 1;

            first.linkId = newLink;
            first.otherPos = this.worldPosition;
            first.linkSubLevelId = ownSubLevel;
            first.cableCount = 1;

            CableAnchorSelection.clear(player.getUUID());
            sync();
            first.sync();
            message(player, "chat.ironnest_addon.cable_linked", 1);
            feedback();
            return InteractionResult.SUCCESS;
        }

        if (isLinked()) {
            int next = player.isShiftKeyDown()
                    ? Math.max(1, cableCount - 1)
                    : Math.min(MAX_CABLES, cableCount + 1);
            setBundleCount(next);
            message(player, "chat.ironnest_addon.bundle_count", next);
            feedback();
            return InteractionResult.SUCCESS;
        }

        CableAnchorSelection.set(player.getUUID(), level.dimension(), ownSubLevel, worldPosition);
        message(player, "chat.ironnest_addon.first_anchor");
        feedback();
        return InteractionResult.SUCCESS;
    }

    private void setBundleCount(int count) {
        int clamped = Mth.clamp(count, 1, MAX_CABLES);
        this.cableCount = clamped;
        sync();

        CableAnchorBlockEntity partner = CableAnchorRegistry.find(level, linkSubLevelId, otherPos);
        if (partner != null && partner.linkId != null && partner.linkId.equals(linkId)) {
            partner.cableCount = clamped;
            partner.sync();
        }
    }

    private void unlinkIfLinked() {
        if (linkId == null) return;
        unlinkPartner();
        clearLinkFields();
        sync();
    }

    private void unlinkPartner() {
        CableAnchorBlockEntity partner = CableAnchorRegistry.find(level, linkSubLevelId, otherPos);
        if (partner != null && partner.linkId != null && partner.linkId.equals(linkId)) {
            partner.clearLinkFields();
            partner.sync();
        }
    }

    private void clearLinkFields() {
        this.linkId = null;
        this.otherPos = null;
        this.linkSubLevelId = null;
        this.cableCount = 0;
    }

    private void sync() {
        setChanged();
        if (level != null) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    private static void message(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), false);
    }

    private void feedback() {
        if (level != null) {
            level.playSound(null, worldPosition, SoundEvents.UI_BUTTON_CLICK.value(),
                    SoundSource.BLOCKS, 0.6f, 1.1f);
        }
    }

    private void writeLinkData(CompoundTag tag) {
        if (linkId == null || otherPos == null) return;
        tag.putUUID(TAG_LINK_ID, linkId);
        tag.putLong(TAG_OTHER_POS, otherPos.asLong());
        tag.putInt(TAG_COUNT, Mth.clamp(cableCount, 1, MAX_CABLES));
        if (linkSubLevelId != null) {
            tag.putUUID(TAG_SUB_LEVEL, linkSubLevelId);
        }
    }

    private void readLinkData(CompoundTag tag) {
        if (tag.hasUUID(TAG_LINK_ID) && tag.contains(TAG_OTHER_POS) && tag.contains(TAG_COUNT)) {
            this.linkId = tag.getUUID(TAG_LINK_ID);
            this.otherPos = BlockPos.of(tag.getLong(TAG_OTHER_POS));
            this.cableCount = Mth.clamp(tag.getInt(TAG_COUNT), 1, MAX_CABLES);
            this.linkSubLevelId = tag.hasUUID(TAG_SUB_LEVEL) ? tag.getUUID(TAG_SUB_LEVEL) : null;
        } else {
            clearLinkFields();
        }
        if (level != null) {
            CableAnchorRegistry.register(this);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeLinkData(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        readLinkData(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        writeLinkData(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
