package com.ironnest.sablecache.cache;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;

import java.util.UUID;

/** Server-thread-local state shared by the assembly mixins for one assembly call. */
public final class AssemblyContext {

    private static final ThreadLocal<AssemblyContext> CURRENT = new ThreadLocal<>();

    public final long startedNanos = System.nanoTime();
    public final BlockPos anchorPos;
    public final BlockPos origin;
    /** Constant offset from the assembly origin to the Cache Anchor block. */
    public final BlockPos anchorOffset;
    public final UUID cacheId;
    /** Non-null = restore from cache (Branch V); null = capture after normal assembly (Branch B). */
    public final CachedSubLevelData cachedData;

    public BlockPos plotAnchor;
    public ServerSubLevel subLevel;
    public boolean sectionsUploaded;

    private AssemblyContext(BlockPos anchorPos, BlockPos origin, UUID cacheId, CachedSubLevelData cachedData) {
        this.anchorPos = anchorPos;
        this.origin = origin;
        this.anchorOffset = anchorPos.subtract(origin);
        this.cacheId = cacheId;
        this.cachedData = cachedData;
    }

    public boolean isCached() {
        return this.cachedData != null;
    }

    public static AssemblyContext beginCapture(BlockPos anchorPos, BlockPos origin, UUID cacheId) {
        AssemblyContext ctx = new AssemblyContext(anchorPos, origin, cacheId, null);
        CURRENT.set(ctx);
        return ctx;
    }

    public static AssemblyContext beginRestore(BlockPos anchorPos, BlockPos origin, UUID cacheId,
                                               CachedSubLevelData data) {
        AssemblyContext ctx = new AssemblyContext(anchorPos, origin, cacheId, data);
        CURRENT.set(ctx);
        return ctx;
    }

    public static AssemblyContext current() {
        return CURRENT.get();
    }

    public static void end() {
        CURRENT.remove();
    }
}
