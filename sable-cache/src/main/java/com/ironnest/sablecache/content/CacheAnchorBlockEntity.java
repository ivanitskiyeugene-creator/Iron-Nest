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
import com.ironnest.sablecache.content.CacheAnchorBlock;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Lightweight metadata stored in the anchor's NBT.
 * All heavy physics / collision data lives in {@code data/sable_cache/<cacheId>.dat}.
 */
public class CacheAnchorBlockEntity extends BlockEntity {

    public static final String TAG_CACHE_ID = "cacheId";
    public static final String TAG_IS_VALID = "isValid";

    private UUID cacheId = UUID.randomUUID();
    private boolean isValid = false;

    public CacheAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(SableAssemblyCache.CACHE_ANCHOR_BE.get(), pos, state);
    }

    public UUID getCacheId() {
        return this.cacheId;
    }

    public boolean isValid() {
        return this.isValid;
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
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID(TAG_CACHE_ID)) {
            this.cacheId = tag.getUUID(TAG_CACHE_ID);
        }
        this.isValid = tag.getBoolean(TAG_IS_VALID);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!(this.level instanceof ServerLevel serverLevel)) return;
        AnchorRegistry.unregister(serverLevel, this.worldPosition);
        if (!this.isValid) return;
        CachedSubLevelData data = ServerCacheManager.get(serverLevel).get(this.cacheId);
        if (data != null) {
            AnchorRegistry.register(serverLevel, this.worldPosition, this.cacheId, data);
        } else {
            this.isValid = false;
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
