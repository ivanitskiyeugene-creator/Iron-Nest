package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.AssemblyContext;
import com.ironnest.sablecache.cache.CachedSubLevelData;
import com.ironnest.sablecache.cache.ColliderBakeryHelper;
import com.ironnest.sablecache.cache.ServerCacheManager;
import com.ironnest.sablecache.content.CacheAnchorBlock;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;

/**
 * Main assembly interception point.
 *
 * <p>Branch A: no anchor -> 100% original Sable code.
 * <p>Branch B: anchor without a valid cache -> original assembly, then capture results.
 * <p>Branch V: anchor with a valid cache -> skip BFS (see GatherMixin), skip per-block
 * physics (see PhysicsSystemMixin), and bulk-upload cached sections + mass properties.
 */
@Mixin(SubLevelAssemblyHelper.class)
public abstract class SubLevelAssemblyHelperMixin {

    @Inject(method = "assembleBlocks", at = @At("HEAD"))
    private static void sableCache$beginAssembly(ServerLevel level, BlockPos anchor,
                                                 Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                                 CallbackInfoReturnable<ServerSubLevel> cir) {
        CacheAnchorBlockEntity anchorEntity = AnchorRegistry.findAnchorEntity(level, blocks);
        if (anchorEntity == null) return;

        BlockPos anchorPos = anchorEntity.getBlockPos();
        UUID cacheId = anchorEntity.getCacheId();
        CachedSubLevelData data = anchorEntity.isValid()
                ? ServerCacheManager.get(level).get(cacheId)
                : null;
        if (data != null) {
            AssemblyContext.beginRestore(anchorPos, cacheId, data);
        } else {
            AssemblyContext.beginCapture(anchorPos, cacheId);
        }
    }

    @Inject(method = "assembleBlocks", at = @At("RETURN"), cancellable = true)
    private static void sableCache$finishAssembly(ServerLevel level, BlockPos anchor,
                                                  Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                                  CallbackInfoReturnable<ServerSubLevel> cir) {
        AssemblyContext ctx = AssemblyContext.current();
        if (ctx == null) return;
        try {
            ServerSubLevel subLevel = cir.getReturnValue();
            if (subLevel == null || subLevel.isRemoved()) return;

            ServerLevelPlot plot = subLevel.getPlot();
            ServerLevel plotLevel = subLevel.getLevel();
            BlockPos movedAnchor = plot.getCenterBlock();
            if (ctx.plotAnchor == null) ctx.plotAnchor = movedAnchor;

            if (ctx.isCached()) {
                // Bulk-upload cached voxel collider sections (zero geometry re-scan).
                if (!ctx.sectionsUploaded) {
                    Map<CachedSubLevelData.CachedSection, int[]> sections =
                            ColliderBakeryHelper.restoreSections(ctx.cachedData);
                    int originSecX = SectionPos.blockToSectionCoord(movedAnchor.getX());
                    int originSecY = SectionPos.blockToSectionCoord(movedAnchor.getY());
                    int originSecZ = SectionPos.blockToSectionCoord(movedAnchor.getZ());
                    for (Map.Entry<CachedSubLevelData.CachedSection, int[]> entry : sections.entrySet()) {
                        CachedSubLevelData.CachedSection sec = entry.getKey();
                        ColliderBakeryHelper.uploadSection(plotLevel,
                                SectionPos.of(originSecX + sec.x(), originSecY + sec.y(), originSecZ + sec.z()),
                                entry.getValue());
                        ((SubLevelPhysicsSystemAccess) dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.get(plotLevel))
                                .sableCache$addTicket(SectionPos.of(
                                        originSecX + sec.x(), originSecY + sec.y(), originSecZ + sec.z()));
                    }
                    subLevel.updateMergedMassData(1.0f);
                    dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.get(plotLevel)
                            .getPipeline().onStatsChanged(subLevel);
                    ctx.sectionsUploaded = true;
                }
            } else {
                // Branch B: capture pre-computed geometry, colliders and mass properties.
                CachedSubLevelData data = ColliderBakeryHelper.capture(subLevel, ctx.anchorPos);
                ServerCacheManager.get(level).save(ctx.cacheId, data);
                if (plotLevel.getBlockEntity(movedAnchor) instanceof CacheAnchorBlockEntity moved) {
                    moved.setValid(true);
                }
                AnchorRegistry.register(plotLevel, movedAnchor, ctx.cacheId, data);
            }
        } catch (Throwable t) {
            com.ironnest.sablecache.SableAssemblyCache.LOGGER.error(
                    "[SableCache] Cache handling failed; falling back to vanilla Sable assembly", t);
            if (ctx.cacheId != null) ServerCacheManager.get(level).delete(ctx.cacheId);
            AnchorRegistry.unregister(ctx.cacheId);
        } finally {
            AssemblyContext.end();
        }
    }

    /** Helper interface implemented via mixin on SubLevelPhysicsSystem. */
    public interface SubLevelPhysicsSystemAccess {
        void sableCache$addTicket(SectionPos pos);
    }
}
