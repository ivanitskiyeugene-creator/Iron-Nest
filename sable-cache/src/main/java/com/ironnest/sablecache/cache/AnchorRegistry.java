package com.ironnest.sablecache.cache;

import com.ironnest.sablecache.SableAssemblyCache;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-level O(1) index of Cache Anchors and the assembly origins their caches belong to.
 *
 * <p>A cache is identified by its anchor block entity and one or two exact origin
 * positions (the anchor itself, plus the origin used during the first assembly).
 * No block-set scanning or per-block comparison is ever performed, so cached
 * assemblies stay O(1) to recognize while unrelated assemblies (such as a nested
 * sub-level built on top of a cached one) fall back to stock Sable untouched.
 */
public final class AnchorRegistry {

    public record Entry(ServerLevel level, BlockPos anchorPos, BlockPos captureOrigin, UUID cacheId,
                        CachedSubLevelData data) {}

    /** All known anchor positions on a level, including ones not cached yet. */
    private static final Map<ServerLevel, Map<BlockPos, Entry>> ANCHORS = new ConcurrentHashMap<>();
    /** Validated entries, keyed by the exact assembly origins they belong to. */
    private static final Map<ServerLevel, Map<BlockPos, Entry>> BY_ORIGIN = new ConcurrentHashMap<>();

    private AnchorRegistry() {}

    private static Entry anchorEntry(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor)) return null;
        return new Entry(level, pos, anchor.getCaptureOrigin(), anchor.getCacheId(), null);
    }

    /** Registers an anchor that has no valid cache yet, so its first assembly can find it. */
    public static void registerAnchor(ServerLevel level, BlockPos anchorPos) {
        if (level == null || anchorPos == null) return;
        Entry entry = anchorEntry(level, anchorPos);
        if (entry == null) return;
        ANCHORS.computeIfAbsent(level, k -> new ConcurrentHashMap<>()).put(anchorPos, entry);
        Map<BlockPos, Entry> origins = BY_ORIGIN.get(level);
        if (origins != null) origins.values().removeIf(e -> e.anchorPos().equals(anchorPos));
    }

    /** Registers a validated cache under both its anchor position and its capture origin. */
    public static void register(ServerLevel level, BlockPos anchorPos, UUID cacheId,
                                BlockPos captureOrigin, CachedSubLevelData data) {
        if (level == null || data == null) return;
        unregister(level, anchorPos);
        Entry entry = new Entry(level, anchorPos, captureOrigin, cacheId, data);
        ANCHORS.computeIfAbsent(level, k -> new ConcurrentHashMap<>()).put(anchorPos, entry);
        Map<BlockPos, Entry> origins = BY_ORIGIN.computeIfAbsent(level, k -> new ConcurrentHashMap<>());
        origins.put(anchorPos, entry);
        if (captureOrigin != null) origins.put(captureOrigin, entry);
    }

    public static void unregister(ServerLevel level, BlockPos anchorPos) {
        if (level == null || anchorPos == null) return;
        Map<BlockPos, Entry> anchors = ANCHORS.get(level);
        if (anchors != null) anchors.remove(anchorPos);
        Map<BlockPos, Entry> origins = BY_ORIGIN.get(level);
        if (origins != null) origins.values().removeIf(e -> e.anchorPos().equals(anchorPos));
    }

    public static void unregister(UUID cacheId) {
        if (cacheId == null) return;
        for (ServerLevel level : new ArrayList<>(ANCHORS.keySet())) {
            Map<BlockPos, Entry> anchors = ANCHORS.get(level);
            if (anchors == null) continue;
            for (Entry entry : new ArrayList<>(anchors.values())) {
                if (entry.cacheId().equals(cacheId)) unregister(level, entry.anchorPos());
            }
        }
    }

    public static UUID cacheIdAt(ServerLevel level, BlockPos anchorPos) {
        Map<BlockPos, Entry> anchors = ANCHORS.get(level);
        Entry entry = anchors == null ? null : anchors.get(anchorPos);
        return entry == null ? null : entry.cacheId();
    }

    /**
     * O(1) cache lookup for an assembly started at {@code origin}. Returns null for
     * any assembly that is not the exact cached one (including nested sub-levels).
     */
    public static Entry findForOrigin(ServerLevel level, BlockPos origin) {
        if (level == null || origin == null) return null;
        Map<BlockPos, Entry> origins = BY_ORIGIN.get(level);
        Entry entry = origins == null ? null : origins.get(origin);
        if (entry == null) return null;
        if (!(level.getBlockEntity(entry.anchorPos()) instanceof CacheAnchorBlockEntity anchor)
                || !anchor.isValid()
                || !entry.cacheId().equals(anchor.getCacheId())
                || (!origin.equals(entry.anchorPos())
                        && !origin.equals(anchor.getCaptureOrigin()))) {
            unregister(level, entry.anchorPos());
            registerAnchor(level, entry.anchorPos());
            return null;
        }
        return entry;
    }

    /**
     * Finds the anchor for the first (capturing) assembly at {@code origin}.
     * Scans only the few anchor block entities on this level, never structure blocks.
     */
    public static CacheAnchorBlockEntity findForCapture(ServerLevel level, BlockPos origin) {
        if (level == null || origin == null) return null;
        Map<BlockPos, Entry> anchors = ANCHORS.get(level);
        if (anchors == null || anchors.isEmpty()) return null;
        CacheAnchorBlockEntity first = null;
        for (BlockPos pos : new ArrayList<>(anchors.keySet())) {
            if (!(level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor)) {
                unregister(level, pos);
                continue;
            }
            Entry entry = anchors.get(pos);
            if (entry != null && entry.data() != null
                    && !origin.equals(pos)
                    && !origin.equals(entry.captureOrigin())) {
                // Validated cache belongs to a different assembly (e.g. an enclosing sub-level).
                continue;
            }
            if (first != null) {
                SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Multiple Cache Anchors available for assembly at {}; using {}",
                        origin, first.getBlockPos());
                return first;
            }
            first = anchor;
        }
        return first;
    }

    public static void clear(ServerLevel level) {
        ANCHORS.remove(level);
        BY_ORIGIN.remove(level);
    }

    public static void clearAll() {
        ANCHORS.clear();
        BY_ORIGIN.clear();
    }
}
