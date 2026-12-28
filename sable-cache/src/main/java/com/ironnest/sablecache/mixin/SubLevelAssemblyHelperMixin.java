package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.SableAssemblyCache;
import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.AssemblyContext;
import com.ironnest.sablecache.cache.CachedSubLevelData;
import com.ironnest.sablecache.cache.ColliderBakeryHelper;
import com.ironnest.sablecache.cache.ServerCacheManager;
import com.ironnest.sablecache.cache.SubLevelPhysicsSystemAccess;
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
import java.util.concurrent.TimeUnit;

/**
 * Main assembly interception point. Cache identity is O(1): the assembly origin
 * matches the Cache Anchor block (or the exact offset recorded at capture). Any
 * other assembly — including a nested sub-level — runs 100% stock Sable code.
 *
 * <p>Branch A: no anchor -> 100% original Sable code.
 * <p>Branch B: anchor without a valid cache -> original assembly, then capture results.
 * <p>Branch V: anchor with a valid cache -> skip BFS (see GatherMixin), skip per-block
 * physics (see PhysicsSystemMixin), and bulk-upload cached sections + mass properties.
 */
@Mixin(SubLevelAssemblyHelper.class)
public abstract class SubLevelAssemblyHelperMixin {

    @Inject(method = "assembleBlocks", at = @At("HEAD"))
    private static void sableCache$beginAssembly(ServerLevel level, BlockPos origin,
                                                 Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                                 CallbackInfoReturnable<ServerSubLevel> cir) {
        AnchorRegistry.Entry entry = AnchorRegistry.findForOrigin(level, origin);
        if (entry != null) {
            CachedSubLevelData data = ServerCacheManager.get(level).get(entry.cacheId());
            if (data != null) {
                AssemblyContext.beginRestore(entry.anchorPos(), origin, entry.cacheId(), data);
            } else {
                SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Cache file missing for anchor {}; recapturing", entry.anchorPos());
                AssemblyContext.beginCapture(entry.anchorPos(), origin, entry.cacheId());
            }
            return;
        }

        CacheAnchorBlockEntity anchor = AnchorRegistry.findForCapture(level, origin);
        if (anchor == null) return;
        BlockPos anchorPos = anchor.getBlockPos();
        if (!containsBlock(blocks, anchorPos)) {
            SableAssemblyCache.LOGGER.warn(
                    "[SableCache] Anchor {} is not part of the assembled blocks; cache disabled for this assembly",
                    anchorPos);
            return;
        }
        AssemblyContext.beginCapture(anchorPos, origin, anchor.getCacheId());
    }

    @Inject(method = "assembleBlocks", at = @At("RETURN"), cancellable = true)
    private static void sableCache$finishAssembly(ServerLevel level, BlockPos origin,
                                                  Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                                  CallbackInfoReturnable<ServerSubLevel> cir) {
        AssemblyContext ctx = AssemblyContext.current();
        if (ctx == null) return;
        try {
            ServerSubLevel subLevel = cir.getReturnValue();
            if (subLevel == null || subLevel.isRemoved()) return;

            ServerLevelPlot plot = subLevel.getPlot();
            ServerLevel plotLevel = subLevel.getLevel();
            BlockPos predictedAnchor = plot.getCenterBlock().offset(ctx.anchorOffset);
            ctx.plotAnchor = predictedAnchor;

            if (ctx.isCached()) {
                BlockPos movedAnchor = ColliderBakeryHelper.findMovedAnchor(subLevel, ctx.cacheId, predictedAnchor);
                if (movedAnchor == null
                        || !(plotLevel.getBlockEntity(movedAnchor) instanceof CacheAnchorBlockEntity moved)) {
                    SableAssemblyCache.LOGGER.warn(
                            "[SableCache] Cached anchor {} not found in sub-level (origin={}, predicted={}, center={}, offset={}); skipping cache",
                            ctx.anchorPos, ctx.origin, predictedAnchor, plot.getCenterBlock(), ctx.anchorOffset);
                    return;
                }
                moved.setAnchorOffset(ctx.anchorOffset);
                moved.setValid(true);
                AnchorRegistry.register(plotLevel, movedAnchor, ctx.cacheId,
                        moved.getCaptureOrigin(), ctx.anchorOffset, ctx.cachedData);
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
                        ((SubLevelPhysicsSystemAccess) (Object) dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.get(plotLevel))
                                .sableCache$addTicket(SectionPos.of(
                                        originSecX + sec.x(), originSecY + sec.y(), originSecZ + sec.z()));
                    }
                    subLevel.updateMergedMassData(1.0f);
                    dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.get(plotLevel)
                            .getPipeline().onStatsChanged(subLevel);
                    ctx.sectionsUploaded = true;
                }
                SableAssemblyCache.LOGGER.info("[SableCache] Restored {} blocks from cache in {} ms (id={})",
                        ctx.cachedData.relativePositions().size(), elapsedMillis(ctx), ctx.cacheId);
            } else {
                // Branch B: capture pre-computed geometry, colliders and mass properties.
                // The anchor is discovered by cacheId inside the assembled sub-level;
                // all cached positions are stored relative to that exact block.
                ColliderBakeryHelper.CaptureResult result =
                        ColliderBakeryHelper.capture(subLevel, ctx.cacheId, predictedAnchor);
                BlockPos movedAnchor = result.anchorPos();
                ctx.plotAnchor = movedAnchor;
                BlockPos actualOffset = movedAnchor.subtract(ctx.origin);
                if (!(plotLevel.getBlockEntity(movedAnchor) instanceof CacheAnchorBlockEntity moved)) {
                    SableAssemblyCache.LOGGER.warn(
                            "[SableCache] Captured data but anchor {} not readable at {}; skipping cache",
                            ctx.anchorPos, movedAnchor);
                    ServerCacheManager.get(level).delete(ctx.cacheId);
                    return;
                }
                ServerCacheManager.get(level).save(ctx.cacheId, result.data());
                moved.setAnchorOffset(actualOffset);
                moved.setCaptureOrigin(ctx.origin);
                moved.setValid(true);
                AnchorRegistry.register(plotLevel, movedAnchor, ctx.cacheId,
                        ctx.origin, actualOffset, result.data());
                SableAssemblyCache.LOGGER.info("[SableCache] Captured {} blocks to cache in {} ms (id={})",
                        result.data().relativePositions().size(), elapsedMillis(ctx), ctx.cacheId);
            }
        } catch (Throwable t) {
            SableAssemblyCache.LOGGER.error(
                    "[SableCache] Cache handling failed; falling back to vanilla Sable assembly", t);
            if (ctx.cacheId != null) ServerCacheManager.get(level).delete(ctx.cacheId);
            AnchorRegistry.unregister(ctx.cacheId);
        } finally {
            AssemblyContext.end();
        }
    }

    private static long elapsedMillis(AssemblyContext ctx) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - ctx.startedNanos);
    }

    private static boolean containsBlock(Iterable<BlockPos> blocks, BlockPos target) {
        if (blocks instanceof java.util.Collection<?> c) return c.contains(target);
        for (BlockPos p : blocks) if (target.equals(p)) return true;
        return false;
    }
}
