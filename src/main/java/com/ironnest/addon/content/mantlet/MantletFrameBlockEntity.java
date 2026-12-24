package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.content.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create-Copycat-style frame block entity holding the texture/state of an inserted block.
 */
public class MantletFrameBlockEntity extends BlockEntity {

    private BlockState copiedState;

    public MantletFrameBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.MANTLET_FRAME_BE.get(), pos, state);
    }

    public BlockState getCopiedState() { return copiedState; }

    public boolean setCopiedState(BlockState state) {
        if (state == null || state.isAir() || state.getBlock() == ModContent.MANTLET_FRAME.get()) return false;
        this.copiedState = state;
        setChanged();
        if (level != null) {
            BlockState bs = getBlockState();
            level.sendBlockUpdated(worldPosition, bs, bs, Block.UPDATE_CLIENTS);
        }
        return true;
    }

    public void clearCopiedState() {
        this.copiedState = null;
        setChanged();
        if (level != null) {
            BlockState bs = getBlockState();
            level.sendBlockUpdated(worldPosition, bs, bs, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (copiedState != null) tag.put("CopiedState", NbtUtils.writeBlockState(copiedState));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        copiedState = tag.contains("CopiedState")
                ? NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("CopiedState"))
                : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        if (copiedState != null) tag.put("CopiedState", NbtUtils.writeBlockState(copiedState));
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
