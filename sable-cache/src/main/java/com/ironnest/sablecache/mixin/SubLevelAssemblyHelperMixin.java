package com.ironnest.sablecache.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.ironnest.sablecache.SableAssemblyCache;
import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.AssemblyContext;
import com.ironnest.sablecache.cache.CachedSubLevelData;
import com.ironnest.sablecache.cache.ColliderBakeryHelper;
import com.ironnest.sablecache.cache.ServerCacheManager;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Intercepts one complete assembly call. A single wrapper is used instead of
 * separate HEAD/RETURN injectors so nested calls and exceptional exits cannot
 * leave a stale AssemblyContext behind.
 */
@Mixin(SubLevelAssemblyHelper.class)
public abstract class SubLevelAssemblyHelperMixin {

    @WrapMethod(method = "assembleBlocks")
    private static ServerSubLevel sableCache$assembleBlocks(ServerLevel level, BlockPos origin,
                                                            Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                                            Operation<ServerSubLevel> original) {
        Iterable<BlockPos> assemblyBlocks = snapshotIfNeeded(blocks);
        AssemblyContext ctx;
        try {
            ctx = beginAssembly(level, origin, assemblyBlocks);
        } catch (Throwable t) {
            SableAssemblyCache.LOGGER.error("[SableCache] Could not inspect assembly; using stock Sable", t);
            ctx = AssemblyContext.beginPassthrough(origin);
        }

        try {
            ServerSubLevel subLevel = original.call(level, origin, assemblyBlocks, bounds);
            finishAssembly(level, subLevel, ctx);
            return subLevel;
        } finally {
            AssemblyContext.end(ctx);
        }
    }

    private static AssemblyContext beginAssembly(ServerLevel level, BlockPos origin,
                                                  Iterable<BlockPos> blocks) {
        AnchorRegistry.Entry entry = AnchorRegistry.findForOrigin(level, origin);
        if (entry != null && containsBlock(blocks, entry.anchorPos())) {
            CachedSubLevelData data = ServerCacheManager.get(level).get(entry.cacheId());
            if (data != null && AnchorRegistry.matchesAssembly(level, entry, data, blocks)) {
                return AssemblyContext.beginRestore(entry.anchorPos(), origin, entry.cacheId(), data);
            }
            if (data != null) {
                SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Cache for anchor {} no longer matches the assembly; recapturing",
                        entry.anchorPos());
            } else {
                SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Cache file missing for anchor {}; recapturing", entry.anchorPos());
            }
            return AssemblyContext.beginCapture(entry.anchorPos(), origin, entry.cacheId());
        }

        CacheAnchorBlockEntity anchor = AnchorRegistry.findForCapture(level, origin, blocks);
        if (anchor == null || !containsBlock(blocks, anchor.getBlockPos())) {
            return AssemblyContext.beginPassthrough(origin);
        }
        return AssemblyContext.beginCapture(anchor.getBlockPos(), origin, anchor.getCacheId());
    }

    private static void finishAssembly(ServerLevel level, ServerSubLevel subLevel,
                                       AssemblyContext ctx) {
        if (ctx.anchorPos == null || subLevel == null || subLevel.isRemoved()) return;
        try {
            ServerLevel plotLevel = subLevel.getLevel();
            ServerLevelPlot plot = subLevel.getPlot();
            if (ctx.plotAnchor == null) {
                ctx.plotAnchor = plot.getCenterBlock().offset(ctx.anchorOffset);
            }
            ctx.subLevel = subLevel;

            if (ctx.isCached()) {
                restoreCachedAssembly(level, subLevel, plotLevel, ctx);
            } else {
                captureAssembly(level, subLevel, plotLevel, ctx);
            }
        } catch (Throwable t) {
            SableAssemblyCache.LOGGER.error(
                    "[SableCache] Cache handling failed; rebuilding mass data from the assembled blocks", t);
            invalidate(level, ctx);
            recoverMass(subLevel, ctx);
        }
    }

    private static void restoreCachedAssembly(ServerLevel level, ServerSubLevel subLevel,
                                               ServerLevel plotLevel, AssemblyContext ctx) {
        BlockPos movedAnchor = ColliderBakeryHelper.findMovedAnchor(subLevel, ctx.cacheId);
        CacheAnchorBlockEntity moved = null;
        if (movedAnchor != null
                && plotLevel.getBlockEntity(movedAnchor) instanceof CacheAnchorBlockEntity anchor) {
            moved = anchor;
        }

        // Cached mass is expressed relative to the predicted anchor. If the
        // actual transform differs, rebuild instead of applying a wrong offset.
        if (movedAnchor == null || moved == null || !movedAnchor.equals(ctx.plotAnchor)) {
            SableAssemblyCache.LOGGER.warn(
                    "[SableCache] Cached anchor {} not found at predicted position {}; rebuilding mass data",
                    ctx.cacheId, ctx.plotAnchor);
            invalidate(level, ctx);
            recoverMass(subLevel, ctx);
            return;
        }

        BlockPos captureOrigin = moved.getCaptureOrigin();
        if (captureOrigin == null || captureOrigin.equals(BlockPos.ZERO)) captureOrigin = ctx.origin;
        moved.setCaptureOrigin(captureOrigin);
        moved.setAnchorOffset(ctx.anchorOffset);
        moved.setValid(true);
        AnchorRegistry.register(plotLevel, movedAnchor, ctx.cacheId,
                captureOrigin, ctx.anchorOffset, ctx.cachedData);

        // Sable has already updated colliders through its normal block-change
        // path. Only the cached mass needs to be published to the pipeline.
        subLevel.updateMergedMassData(1.0f);
        SubLevelPhysicsSystem.get(plotLevel).getPipeline().onStatsChanged(subLevel);
        SableAssemblyCache.LOGGER.info(
                "[SableCache] Restored {} blocks from cache in {} ms (id={}, sub-level={})",
                ctx.cachedData.relativePositions().size(), elapsedMillis(ctx), ctx.cacheId, subLevel.getUniqueId());
    }

    private static void captureAssembly(ServerLevel level, ServerSubLevel subLevel,
                                        ServerLevel plotLevel, AssemblyContext ctx) {
        ColliderBakeryHelper.CaptureResult result = ColliderBakeryHelper.capture(subLevel, ctx.cacheId);
        if (result.data().relativePositions().isEmpty()) {
            SableAssemblyCache.LOGGER.warn(
                    "[SableCache] Refusing to save empty cache for sub-level {} (id={})",
                    subLevel.getUniqueId(), ctx.cacheId);
            invalidate(level, ctx);
            return;
        }

        BlockPos movedAnchor = result.anchorPos();
        if (!(plotLevel.getBlockEntity(movedAnchor) instanceof CacheAnchorBlockEntity moved)) {
            SableAssemblyCache.LOGGER.warn(
                    "[SableCache] Captured data but anchor {} not readable; skipping cache",
                    movedAnchor);
            invalidate(level, ctx);
            return;
        }

        // All cached positions and sections are relative to movedAnchor. The
        // source origin is metadata only and must never be subtracted from a
        // destination-plot coordinate.
        BlockPos anchorOffset = ctx.anchorOffset;
        ServerCacheManager.get(level).save(ctx.cacheId, result.data());
        moved.setCaptureOrigin(ctx.origin);
        moved.setAnchorOffset(anchorOffset);
        moved.setValid(true);
        AnchorRegistry.register(plotLevel, movedAnchor, ctx.cacheId,
                ctx.origin, anchorOffset, result.data());
        ctx.plotAnchor = movedAnchor;
        SableAssemblyCache.LOGGER.info(
                "[SableCache] Captured {} blocks to cache in {} ms (id={}, sub-level={})",
                result.data().relativePositions().size(), elapsedMillis(ctx), ctx.cacheId, subLevel.getUniqueId());
    }

    private static void invalidate(ServerLevel level, AssemblyContext ctx) {
        if (ctx.cacheId == null) return;
        ServerCacheManager.get(level).delete(ctx.cacheId);
        AnchorRegistry.unregister(ctx.cacheId);
    }

    private static void recoverMass(ServerSubLevel subLevel, AssemblyContext ctx) {
        if (subLevel == null || !ctx.isCached()) return;
        try {
            ctx.massRestoreEnabled = false;
            subLevel.buildMassTracker();
            subLevel.updateMergedMassData(1.0f);
            SubLevelPhysicsSystem.get(subLevel.getLevel()).getPipeline().onStatsChanged(subLevel);
        } catch (Throwable t) {
            SableAssemblyCache.LOGGER.error("[SableCache] Could not rebuild mass data", t);
        }
    }

    private static Iterable<BlockPos> snapshotIfNeeded(Iterable<BlockPos> blocks) {
        if (blocks == null || blocks instanceof Collection<?>) return blocks;
        // Sable iterates its input several times. Materialize one-shot iterables
        // once so cache validation does not consume the assembly itself.
        List<BlockPos> copy = new ArrayList<>();
        for (BlockPos pos : blocks) copy.add(pos);
        return copy;
    }

    private static long elapsedMillis(AssemblyContext ctx) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - ctx.startedNanos);
    }

    private static boolean containsBlock(Iterable<BlockPos> blocks, BlockPos target) {
        if (target == null || blocks == null) return false;
        if (blocks instanceof Collection<?> collection) return collection.contains(target);
        for (BlockPos pos : blocks) if (target.equals(pos)) return true;
        return false;
    }
}
