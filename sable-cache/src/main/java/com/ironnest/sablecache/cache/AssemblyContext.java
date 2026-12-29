package com.ironnest.sablecache.cache;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/**
 * Server-thread-local state shared by the assembly mixins.
 *
 * <p>Every {@code assembleBlocks} call gets its own frame, including calls which
 * do not use the cache. A nested assembly therefore cannot consume or overwrite
 * the frame of its enclosing assembly. The top frame is the one visible to the
 * Sable hooks; when the nested call finishes, the enclosing frame becomes
 * current again.
 */
public final class AssemblyContext {

    private static final ThreadLocal<Deque<AssemblyContext>> CURRENT =
            ThreadLocal.withInitial(ArrayDeque::new);

    public final long startedNanos = System.nanoTime();
    /** Null only for a pass-through frame belonging to an unrelated assembly. */
    public final BlockPos anchorPos;
    public final BlockPos origin;
    /** Offset from this assembly origin to the Cache Anchor block. */
    public final BlockPos anchorOffset;
    /** Null only for a pass-through frame. */
    public final UUID cacheId;
    /** Non-null = restore from cache (Branch V); null = capture after normal assembly (Branch B). */
    public final CachedSubLevelData cachedData;

    public BlockPos plotAnchor;
    public ServerSubLevel subLevel;
    /** Set false if a cache restore has to fall back to a real mass scan. */
    public boolean massRestoreEnabled = true;
    public boolean massRestored;

    private AssemblyContext(BlockPos anchorPos, BlockPos origin, UUID cacheId,
                            CachedSubLevelData cachedData) {
        this.anchorPos = anchorPos;
        this.origin = origin;
        this.anchorOffset = anchorPos == null ? null : anchorPos.subtract(origin);
        this.cacheId = cacheId;
        this.cachedData = cachedData;
    }

    public boolean isCached() {
        return this.cachedData != null;
    }

    /** Starts a frame for an assembly which must run with stock Sable behaviour. */
    public static AssemblyContext beginPassthrough(BlockPos origin) {
        return push(new AssemblyContext(null, origin, null, null));
    }

    public static AssemblyContext beginCapture(BlockPos anchorPos, BlockPos origin, UUID cacheId) {
        return push(new AssemblyContext(anchorPos, origin, cacheId, null));
    }

    public static AssemblyContext beginRestore(BlockPos anchorPos, BlockPos origin, UUID cacheId,
                                               CachedSubLevelData data) {
        return push(new AssemblyContext(anchorPos, origin, cacheId, data));
    }

    private static AssemblyContext push(AssemblyContext context) {
        CURRENT.get().push(context);
        return context;
    }

    public static AssemblyContext current() {
        return CURRENT.get().peek();
    }

    /** True while any frame on this thread belongs to a cache capture or restore. */
    public static boolean isCacheAssemblyActive() {
        for (AssemblyContext context : CURRENT.get()) {
            if (context.cacheId != null) return true;
        }
        return false;
    }

    /** Pops exactly the frame belonging to the returning assembly. */
    public static void end(AssemblyContext expected) {
        Deque<AssemblyContext> stack = CURRENT.get();
        if (stack.isEmpty()) {
            CURRENT.remove();
            return;
        }
        if (stack.peek() == expected) {
            stack.pop();
        } else {
            // This is only a defensive recovery path for an exceptional nested call.
            // Never leave a stale frame behind and let it affect the next assembly.
            stack.remove(expected);
        }
        if (stack.isEmpty()) CURRENT.remove();
    }
}
