package com.ironnest.sablecache.cache;

import com.ironnest.sablecache.SableAssemblyCache;
import com.ironnest.sablecache.content.CacheAnchorBlock;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Spatial index of Cache Anchors and the block positions covered by their caches.
 *
 * <p>The index is keyed by both the position and the containing sub-level. This
 * matters because a position in a nested plot is not the same assembly as the
 * same numeric position in the enclosing plot. Origin lookup is a map lookup;
 * callers separately validate the cached states before using a hit.
 */
public final class AnchorRegistry {

    public record Entry(ServerLevel level, BlockPos anchorPos, BlockPos captureOrigin,
                        BlockPos anchorOffset, UUID cacheId, CachedSubLevelData data,
                        UUID frame) {}

    private record Key(UUID frame, BlockPos pos) {}

    /** Current anchor positions, including anchors which do not have a cache yet. */
    private static final Map<ServerLevel, Map<Key, Entry>> ANCHORS = new ConcurrentHashMap<>();
    /** Every cached block position -> its cache entry. */
    private static final Map<ServerLevel, Map<Key, Entry>> BY_BLOCK = new ConcurrentHashMap<>();
    /** Stable cache id -> current entry, used when an anchor moves between world and plot. */
    private static final Map<ServerLevel, Map<UUID, Entry>> BY_CACHE_ID = new ConcurrentHashMap<>();

    private AnchorRegistry() {}

    private static UUID frameFor(ServerLevel level, BlockPos pos) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        LevelPlot plot = container.getPlot(new ChunkPos(pos));
        if (plot == null) return null;
        SubLevel subLevel = plot.getSubLevel();
        return subLevel == null ? null : subLevel.getUniqueId();
    }

    private static Key keyFor(ServerLevel level, BlockPos pos) {
        return new Key(frameFor(level, pos), pos);
    }

    private static Map<Key, Entry> anchors(ServerLevel level) {
        return ANCHORS.computeIfAbsent(level, ignored -> new ConcurrentHashMap<>());
    }

    private static Map<Key, Entry> blocks(ServerLevel level) {
        return BY_BLOCK.computeIfAbsent(level, ignored -> new ConcurrentHashMap<>());
    }

    private static Map<UUID, Entry> cacheIds(ServerLevel level) {
        return BY_CACHE_ID.computeIfAbsent(level, ignored -> new ConcurrentHashMap<>());
    }

    private static void removeEntry(ServerLevel level, Entry entry) {
        Map<Key, Entry> anchorMap = ANCHORS.get(level);
        if (anchorMap != null) anchorMap.values().removeIf(value -> value.cacheId().equals(entry.cacheId()));
        Map<Key, Entry> blockMap = BY_BLOCK.get(level);
        if (blockMap != null) blockMap.values().removeIf(value -> value.cacheId().equals(entry.cacheId()));
        Map<UUID, Entry> idMap = BY_CACHE_ID.get(level);
        if (idMap != null) idMap.values().removeIf(value -> value.cacheId().equals(entry.cacheId()));
    }

    private static void putEntry(Entry entry) {
        ServerLevel level = entry.level();
        removeEntry(level, entry);

        Key anchorKey = new Key(entry.frame(), entry.anchorPos());
        anchors(level).put(anchorKey, entry);
        cacheIds(level).put(entry.cacheId(), entry);

        if (entry.data() == null) return;
        Map<Key, Entry> blockMap = blocks(level);
        // The anchor itself is part of the cached assembly even if a malformed or
        // old cache did not include it in RelPositions.
        blockMap.put(anchorKey, entry);
        for (BlockPos relative : entry.data().relativePositions()) {
            Key key = new Key(entry.frame(), entry.anchorPos().offset(relative));
            Entry previous = blockMap.putIfAbsent(key, entry);
            if (previous != null && !previous.cacheId().equals(entry.cacheId())) {
                // Do not let overlapping structures silently steal each other's
                // cache. The affected assembly will take the safe recapture path.
                blockMap.remove(key, entry);
                SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Overlapping cached block {} in sub-level {}; cache index not overwritten",
                        key.pos(), entry.frame());
            }
        }
    }

    /** Registers or relocates an anchor without throwing away its persistent cache. */
    public static void registerAnchor(ServerLevel level, BlockPos anchorPos) {
        if (level == null || anchorPos == null) return;
        if (!(level.getBlockEntity(anchorPos) instanceof CacheAnchorBlockEntity anchor)) {
            unregister(level, anchorPos);
            return;
        }

        UUID cacheId = anchor.getCacheId();
        Entry previous = cacheIds(level).get(cacheId);
        CachedSubLevelData data = previous == null ? null : previous.data();
        if (data == null && anchor.isValid()) {
            data = ServerCacheManager.get(level).get(cacheId);
        }

        BlockPos captureOrigin = anchor.getCaptureOrigin();
        BlockPos anchorOffset = anchor.getAnchorOffset();
        if (previous != null) {
            // During a Sable move the new block entity can briefly contain
            // default metadata. Keep the validated values until NBT is loaded.
            if (captureOrigin == null || captureOrigin.equals(BlockPos.ZERO)) {
                captureOrigin = previous.captureOrigin();
            }
            if (anchorOffset == null || anchorOffset.equals(BlockPos.ZERO)) {
                anchorOffset = previous.anchorOffset();
            }
        }

        putEntry(new Entry(level, anchorPos, captureOrigin, anchorOffset,
                cacheId, data, frameFor(level, anchorPos)));
    }

    /** Registers a validated cache at the anchor's current position. */
    public static void register(ServerLevel level, BlockPos anchorPos, UUID cacheId,
                                BlockPos captureOrigin, BlockPos anchorOffset, CachedSubLevelData data) {
        if (level == null || anchorPos == null || cacheId == null || data == null) return;
        putEntry(new Entry(level, anchorPos, captureOrigin, anchorOffset,
                cacheId, data, frameFor(level, anchorPos)));
    }

    public static void unregister(ServerLevel level, BlockPos anchorPos) {
        if (level == null || anchorPos == null) return;
        Entry entry = anchors(level).get(keyFor(level, anchorPos));
        if (entry == null && level.getBlockEntity(anchorPos) instanceof CacheAnchorBlockEntity anchor) {
            Entry byId = cacheIds(level).get(anchor.getCacheId());
            // A removed source block entity must not unregister a relocated
            // anchor which has the same cacheId at a different position.
            if (byId != null && byId.anchorPos().equals(anchorPos)) entry = byId;
        }
        if (entry != null) removeEntry(level, entry);
    }

    public static void unregister(UUID cacheId) {
        if (cacheId == null) return;
        for (ServerLevel level : new ArrayList<>(ANCHORS.keySet())) {
            Map<UUID, Entry> idMap = BY_CACHE_ID.get(level);
            if (idMap == null) continue;
            for (Entry entry : new ArrayList<>(idMap.values())) {
                if (entry.cacheId().equals(cacheId)) removeEntry(level, entry);
            }
        }
    }

    public static UUID cacheIdAt(ServerLevel level, BlockPos anchorPos) {
        if (level == null || anchorPos == null) return null;
        Entry entry = anchors(level).get(keyFor(level, anchorPos));
        return entry == null ? null : entry.cacheId();
    }

    /**
     * O(1) lookup for an assembly origin. The origin may be any block in the
     * cached structure, not necessarily the block chosen as Sable's assembly
     * anchor by another mod.
     */
    public static Entry findForOrigin(ServerLevel level, BlockPos origin) {
        if (level == null || origin == null) return null;
        Entry entry = blocks(level).get(keyFor(level, origin));
        if (entry == null) entry = anchors(level).get(keyFor(level, origin));
        if (entry == null) return null;
        if (!(level.getBlockEntity(entry.anchorPos()) instanceof CacheAnchorBlockEntity anchor)
                || !anchor.isValid()
                || !entry.cacheId().equals(anchor.getCacheId())) {
            return null;
        }
        return entry;
    }

    /**
     * Checks that every captured block still has the same state. This check is
     * deliberately conservative: a stale cache must fall back to a normal gather.
     */
    public static boolean isCurrent(ServerLevel level, Entry entry, CachedSubLevelData data) {
        if (level == null || entry == null || data == null || data.relativePositions().isEmpty()) return false;
        if (data.relativePositions().size() != data.stateSignatures().size()) return false;
        if (!(level.getBlockEntity(entry.anchorPos()) instanceof CacheAnchorBlockEntity anchor)
                || !anchor.isValid() || !entry.cacheId().equals(anchor.getCacheId())) return false;

        boolean anchorFound = false;
        for (int i = 0; i < data.relativePositions().size(); i++) {
            BlockPos pos = entry.anchorPos().offset(data.relativePositions().get(i));
            if (pos.equals(entry.anchorPos())) anchorFound = true;
            if (!CacheAnchorBlock.signature(level.getBlockState(pos)).equals(data.stateSignatures().get(i))) return false;
        }
        return anchorFound;
    }

    /** Checks both the persisted states and the exact non-air assembly candidate set in one pass. */
    public static boolean matchesAssembly(ServerLevel level, Entry entry, CachedSubLevelData data,
                                          Iterable<BlockPos> blocks) {
        if (level == null || entry == null || data == null || blocks == null
                || data.relativePositions().isEmpty()
                || data.relativePositions().size() != data.stateSignatures().size()) return false;
        if (!(level.getBlockEntity(entry.anchorPos()) instanceof CacheAnchorBlockEntity anchor)
                || !anchor.isValid() || !entry.cacheId().equals(anchor.getCacheId())) return false;

        Map<BlockPos, String> actual = new HashMap<>();
        for (BlockPos pos : blocks) {
            if (pos == null) return false;
            var state = level.getBlockState(pos);
            if (!state.isAir()) actual.put(pos, CacheAnchorBlock.signature(state));
        }
        if (actual.size() != data.relativePositions().size()) return false;

        boolean anchorFound = false;
        for (int i = 0; i < data.relativePositions().size(); i++) {
            BlockPos pos = entry.anchorPos().offset(data.relativePositions().get(i));
            if (pos.equals(entry.anchorPos())) anchorFound = true;
            String signature = actual.get(pos);
            if (signature == null || !signature.equals(data.stateSignatures().get(i))) return false;
        }
        return anchorFound;
    }

    /**
     * Finds the anchor belonging to this exact assembly candidate set.
     * Only registered anchor positions are checked; an ambiguous set falls back
     * to stock Sable.
     */
    public static CacheAnchorBlockEntity findForCapture(ServerLevel level, BlockPos origin,
                                                         Iterable<BlockPos> blocks) {
        if (level == null || origin == null || blocks == null) return null;
        UUID originFrame = frameFor(level, origin);
        CacheAnchorBlockEntity first = null;

        // This also covers a newly placed anchor whose block entity has not yet
        // gone through onLoad, without scanning the rest of the structure.
        if (level.getBlockEntity(origin) instanceof CacheAnchorBlockEntity originAnchor
                && containsBlock(blocks, origin)) {
            first = originAnchor;
        }

        for (Entry entry : new ArrayList<>(anchors(level).values())) {
            if (!Objects.equals(originFrame, entry.frame())) continue;
            BlockPos pos = entry.anchorPos();
            if (!containsBlock(blocks, pos)) continue;
            if (!(level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor)) {
                unregister(level, pos);
                continue;
            }
            if (first != null && !first.getBlockPos().equals(pos)) {
                SableAssemblyCache.LOGGER.warn(
                        "[SableCache] Multiple Cache Anchors in one assembly at {} and {}; using stock assembly",
                        first.getBlockPos(), pos);
                return null;
            }
            first = anchor;
        }
        return first;
    }

    private static boolean containsBlock(Iterable<BlockPos> blocks, BlockPos target) {
        if (blocks instanceof Collection<?> collection) return collection.contains(target);
        for (BlockPos pos : blocks) if (target.equals(pos)) return true;
        return false;
    }

    public static void clear(ServerLevel level) {
        ANCHORS.remove(level);
        BY_BLOCK.remove(level);
        BY_CACHE_ID.remove(level);
    }

    public static void clearAll() {
        ANCHORS.clear();
        BY_BLOCK.clear();
        BY_CACHE_ID.clear();
    }
}
