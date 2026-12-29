package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.CachedSubLevelData;
import com.ironnest.sablecache.cache.ServerCacheManager;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.FrontierPredicate;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.GatherResult;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Set;

/** Uses a validated cache to skip the BFS / flood-fill when the structure is unchanged. */
@Mixin(SubLevelAssemblyHelper.class)
public abstract class SubLevelAssemblyHelperGatherMixin {

    @Inject(method = "gatherConnectedBlocks", at = @At("HEAD"), cancellable = true)
    private static void sableCache$skipFloodFill(BlockPos gatherOrigin, ServerLevel level,
                                                 int maximumBlocksToAssemble,
                                                 @Nullable FrontierPredicate frontierPredicate,
                                                 CallbackInfoReturnable<GatherResult> cir) {
        // A custom frontier predicate can intentionally select a different set.
        if (frontierPredicate != null) return;
        AnchorRegistry.Entry entry = AnchorRegistry.findForOrigin(level, gatherOrigin);
        if (entry == null) return;

        if (!(level.getBlockEntity(entry.anchorPos()) instanceof CacheAnchorBlockEntity anchor)) {
            AnchorRegistry.unregister(level, entry.anchorPos());
            return;
        }
        CachedSubLevelData data = ServerCacheManager.get(level).get(entry.cacheId());
        if (data == null) {
            anchor.setValid(false);
            AnchorRegistry.unregister(level, entry.anchorPos());
            AnchorRegistry.registerAnchor(level, entry.anchorPos());
            return;
        }
        if (!AnchorRegistry.isCurrent(level, entry, data)) {
            // Let Sable gather the current structure and recapture it afterwards.
            return;
        }

        Set<BlockPos> blocks = new HashSet<>(data.relativePositions().size() * 2);
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos rel : data.relativePositions()) {
            BlockPos pos = entry.anchorPos().offset(rel);
            blocks.add(pos);
            minX = Math.min(minX, pos.getX()); maxX = Math.max(maxX, pos.getX());
            minY = Math.min(minY, pos.getY()); maxY = Math.max(maxY, pos.getY());
            minZ = Math.min(minZ, pos.getZ()); maxZ = Math.max(maxZ, pos.getZ());
        }
        if (blocks.isEmpty()) {
            // An empty in-memory entry is corrupt too; use the real BFS instead
            // of turning it into a successful-looking empty assembly.
            anchor.setValid(false);
            AnchorRegistry.unregister(level, entry.anchorPos());
            AnchorRegistry.registerAnchor(level, entry.anchorPos());
            return;
        }
        if (blocks.size() > maximumBlocksToAssemble) {
            cir.setReturnValue(new GatherResult(null, blocks.size() + 1, null, GatherResult.State.TOO_MANY_BLOCKS));
            return;
        }
        cir.setReturnValue(new GatherResult(blocks, blocks.size(),
                new BoundingBox3i(minX, minY, minZ, maxX, maxY, maxZ), GatherResult.State.SUCCESS));
    }
}
