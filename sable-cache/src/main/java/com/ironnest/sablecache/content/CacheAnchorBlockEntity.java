package com.ironnest.sablecache.content;

import com.ironnest.sablecache.SableAssemblyCache;
import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.CachedSubLevelData;
import com.ironnest.sablecache.cache.ServerCacheManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Lightweight metadata stored in the anchor's NBT.
 * All heavy physics / collision data lives in {@code data/sable_cache/<cacheId>.dat}.
 */
public class CacheAnchorBlockEntity extends BlockEntity {

    public static final String TAG_CACHE_ID = "cacheId";
    public static final String TAG_IS_VALID = "isValid";
    public static final String TAG_CAPTURE_ORIGIN = "captureOrigin";
    public static final String TAG_ANCHOR_OFFSET = "anchorOffset";

    private UUID cacheId = UUID.randomUUID();
    private boolean isValid = false;
    /** The assembly origin of the first (capturing) assembly. */
    private BlockPos captureOrigin = BlockPos.ZERO;
    /** Constant offset anchorPos - captureOrigin, used for O(1) cache identification. */
    private BlockPos anchorOffset = BlockPos.ZERO;

    public CacheAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(SableAssemblyCache.CACHE_ANCHOR_BE.get(), pos, state);
    }

    public UUID getCacheId() {
        return this.cacheId;
    }

    public boolean isValid() {
        return this.isValid;
    }

    public BlockPos getCaptureOrigin() {
        return this.captureOrigin;
    }

    public BlockPos getAnchorOffset() {
        return this.anchorOffset;
    }

    public void setCaptureOrigin(BlockPos captureOrigin) {
        if (this.captureOrigin.equals(captureOrigin)) return;
        this.captureOrigin = captureOrigin;
        this.setChanged();
    }

    public void setAnchorOffset(BlockPos anchorOffset) {
        if (this.anchorOffset.equals(anchorOffset)) return;
        this.anchorOffset = anchorOffset;
        this.setChanged();
    }

    public void setValid(boolean valid) {
        if (this.isValid == valid) return;
        this.isValid = valid;
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            BlockState state = this.level.getBlockState(this.worldPosition);
            if (state.getBlock() instanceof CacheAnchorBlock
                    && state.getValue(CacheAnchorBlock.CACHED) != valid) {
                this.level.setBlock(this.worldPosition, state.setValue(CacheAnchorBlock.CACHED, valid), 3);
            } else {
                this.level.sendBlockUpdated(this.worldPosition, state, state, 3);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID(TAG_CACHE_ID, this.cacheId);
        tag.putBoolean(TAG_IS_VALID, this.isValid);
        tag.putIntArray(TAG_CAPTURE_ORIGIN, new int[]{
                this.captureOrigin.getX(), this.captureOrigin.getY(), this.captureOrigin.getZ()});
        tag.putIntArray(TAG_ANCHOR_OFFSET, new int[]{
                this.anchorOffset.getX(), this.anchorOffset.getY(), this.anchorOffset.getZ()});
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID(TAG_CACHE_ID)) {
            this.cacheId = tag.getUUID(TAG_CACHE_ID);
        }
        this.isValid = tag.getBoolean(TAG_IS_VALID);
        int[] origin = tag.getIntArray(TAG_CAPTURE_ORIGIN);
        if (origin.length == 3) {
            this.captureOrigin = new BlockPos(origin[0], origin[1], origin[2]);
        }
        int[] offset = tag.getIntArray(TAG_ANCHOR_OFFSET);
        if (offset.length == 3) {
            this.anchorOffset = new BlockPos(offset[0], offset[1], offset[2]);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!(this.level instanceof ServerLevel serverLevel)) return;
        AnchorRegistry.unregister(serverLevel, this.worldPosition);
        if (!this.isValid) {
            AnchorRegistry.registerAnchor(serverLevel, this.worldPosition);
            return;
        }
        CachedSubLevelData data = ServerCacheManager.get(serverLevel).get(this.cacheId);
        if (data != null) {
            AnchorRegistry.register(serverLevel, this.worldPosition,
                    this.cacheId, this.captureOrigin, this.anchorOffset, data);
        } else {
            this.isValid = false;
            AnchorRegistry.registerAnchor(serverLevel, this.worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (this.level instanceof ServerLevel serverLevel) {
            AnchorRegistry.unregister(serverLevel, this.worldPosition);
        }
        super.setRemoved();
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveWithFullMetadata(registries);
    }
}
