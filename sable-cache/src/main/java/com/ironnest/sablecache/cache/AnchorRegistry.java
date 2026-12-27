package com.ironnest.sablecache.cache;

import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-level spatial index of cached anchors and the block positions they cover.
 * Enables O(1) cache hits at {@code gatherConnectedBlocks} without any BFS.
 */
public final class AnchorRegistry {

    public record Entry(ServerLevel level, BlockPos anchorPos, UUID cacheId,
                        CachedSubLevelData data, Map<BlockPos, BlockPos> blockToAnchor) {
        public boolean covers(BlockPos pos) {
            return this.blockToAnchor.containsKey(pos);
        }
    }

    private static final Map<ServerLevel, List<Entry>> ENTRIES = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, Entry>> BY_BLOCK = new ConcurrentHashMap<>();

    private AnchorRegistry() {}

    public static void register(ServerLevel level, BlockPos anchorPos, UUID cacheId, CachedSubLevelData data) {
        if (level == null || data == null) return;
        unregister(level, anchorPos);
        Map<BlockPos, BlockPos> blockToAnchor = new HashMap<>();
        for (BlockPos rel : data.relativePositions()) {
            blockToAnchor.put(anchorPos.offset(rel), anchorPos);
        }
        Entry entry = new Entry(level, anchorPos, cacheId, data, Map.copyOf(blockToAnchor));
        ENTRIES.computeIfAbsent(level, k -> new ArrayList<>()).add(entry);
        BY_BLOCK.computeIfAbsent(level, k -> new ConcurrentHashMap<>()).putAll(blockToAnchor.entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> entry)));
    }

    public static void unregister(ServerLevel level, BlockPos anchorPos) {
        if (level == null || anchorPos == null) return;
        List<Entry> list = ENTRIES.get(level);
        if (list != null) {
            list.removeIf(e -> e.anchorPos().equals(anchorPos));
        }
        Map<BlockPos, Entry> byBlock = BY_BLOCK.get(level);
        if (byBlock != null) {
            byBlock.entrySet().removeIf(e -> e.getValue().anchorPos().equals(anchorPos));
        }
    }

    public static void unregister(UUID cacheId) {
        if (cacheId == null) return;
        for (ServerLevel level : ENTRIES.keySet()) {
            List<Entry> list = ENTRIES.get(level);
            if (list == null) continue;
            for (Entry entry : new ArrayList<>(list)) {
                if (entry.cacheId().equals(cacheId)) unregister(level, entry.anchorPos());
            }
        }
    }

    public static Entry findForBlock(ServerLevel level, BlockPos pos) {
        Map<BlockPos, Entry> byBlock = BY_BLOCK.get(level);
        return byBlock == null ? null : byBlock.get(pos);
    }

    public static UUID cacheIdAt(ServerLevel level, BlockPos anchorPos) {
        List<Entry> list = ENTRIES.get(level);
        if (list == null) return null;
        for (Entry entry : list) {
            if (entry.anchorPos().equals(anchorPos)) return entry.cacheId();
        }
        return null;
    }

    /** Finds the cached anchor covering a block of the assembly candidate set. */
    public static Entry findForAnchor(ServerLevel level, Iterable<BlockPos> blocks) {
        List<Entry> list = ENTRIES.get(level);
        if (list == null || list.isEmpty()) return null;
        java.util.Set<BlockPos> set = (blocks instanceof java.util.Set<BlockPos> s)
                ? s
                : new java.util.HashSet<>();
        if (set.isEmpty()) for (BlockPos p : blocks) set.add(p);

        Entry first = null;
        for (Entry entry : list) {
            if (!set.contains(entry.anchorPos())) continue;
            if (!(level.getBlockEntity(entry.anchorPos()) instanceof CacheAnchorBlockEntity)) continue;
            if (!entry.cacheId().equals(((CacheAnchorBlockEntity) level.getBlockEntity(entry.anchorPos())).getCacheId())) continue;
            if (first != null) {
                com.ironnest.sablecache.SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Multiple Cache Anchors detected in one assembly at {} and {}; using first found",
                        first.anchorPos(), entry.anchorPos());
            } else {
                first = entry;
            }
        }
        return first;
    }

    /** Fallback scan for the first anchor in the assembly candidate set (first assembly). */
    public static CacheAnchorBlockEntity findAnchorEntity(ServerLevel level, Iterable<BlockPos> blocks) {
        CacheAnchorBlockEntity first = null;
        for (BlockPos pos : blocks) {
            if (level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor) {
                if (first != null) {
                    com.ironnest.sablecache.SableAssemblyCache.LOGGER.warn(
                            "[SableCache] Multiple Cache Anchors detected in one assembly at {} and {}; using first found",
                            first.getBlockPos(), pos);
                    return first;
                }
                first = anchor;
            }
        }
        return first;
    }

    public static BoundingBox3i boundsOf(Entry entry) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos rel : entry.data().relativePositions()) {
            BlockPos p = entry.anchorPos().offset(rel);
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
        }
        return new BoundingBox3i(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public static void clear(ServerLevel level) {
        ENTRIES.remove(level);
        BY_BLOCK.remove(level);
    }

    public static void clearAll() {
        ENTRIES.clear();
        BY_BLOCK.clear();
    }
}
