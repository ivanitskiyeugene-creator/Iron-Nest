package com.ironnest.sablecache.cache;

import com.ironnest.sablecache.SableAssemblyCache;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Two-tier (RAM + compressed NBT on disk) cache manager, scoped to the running server.
 * Heavy I/O runs on {@link Util#ioPool()}; lookups from the main server thread never block.
 */
public final class ServerCacheManager {

    private static volatile ServerCacheManager instance;

    private final MinecraftServer server;
    private final ConcurrentHashMap<UUID, CachedSubLevelData> ram = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<?>> pendingIo = ConcurrentHashMap.newKeySet();
    private final Path directory;

    private ServerCacheManager(MinecraftServer server) {
        this.server = server;
        this.directory = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("sable_cache");
    }

    public static void start(MinecraftServer server) {
        instance = new ServerCacheManager(server);
        try {
            Files.createDirectories(instance.directory);
        } catch (IOException e) {
            SableAssemblyCache.LOGGER.warn("[SableCache] Could not create cache directory {}", instance.directory, e);
        }
    }

    public static void stop() {
        instance = null;
    }

    public static ServerCacheManager get(Level level) {
        return get(level.getServer());
    }

    public static ServerCacheManager get(MinecraftServer server) {
        ServerCacheManager manager = instance;
        if (manager == null || manager.server != server) {
            synchronized (ServerCacheManager.class) {
                if (instance == null || instance.server != server) start(server);
                manager = instance;
            }
        }
        return manager;
    }

    public Path fileFor(UUID id) {
        return this.directory.resolve(id + ".dat");
    }

    /** RAM -> disk lookup. Corrupt / incompatible files are deleted and treated as a cache miss. */
    public CachedSubLevelData get(UUID id) {
        if (id == null) return null;
        CachedSubLevelData cached = this.ram.get(id);
        if (cached != null) return cached;

        Path file = this.fileFor(id);
        if (!Files.isRegularFile(file)) return null;
        try {
            CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            CachedSubLevelData data = CachedSubLevelData.fromNbt(tag);
            this.ram.put(id, data);
            return data;
        } catch (Exception e) {
            SableAssemblyCache.LOGGER.warn("[SableCache] Discarding corrupt/incompatible cache file {}", file, e);
            this.delete(id);
            return null;
        }
    }

    /** Write to RAM immediately, persist asynchronously to disk. */
    public void save(UUID id, CachedSubLevelData data) {
        if (id == null) return;
        this.ram.put(id, data);
        Path file = this.fileFor(id);
        this.track(CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(this.directory);
                Path tmp = this.directory.resolve(id + ".dat.tmp");
                NbtIo.writeCompressed(data.toNbt(), tmp);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                SableAssemblyCache.LOGGER.error("[SableCache] Failed to write cache file {}", file, e);
            }
        }, Util.ioPool()));
    }

    /** Removes the RAM entry and the file on disk (used by invalidation and block removal). */
    public void delete(UUID id) {
        if (id == null) return;
        this.ram.remove(id);
        Path file = this.fileFor(id);
        this.track(CompletableFuture.runAsync(() -> {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                SableAssemblyCache.LOGGER.warn("[SableCache] Failed to delete cache file {}", file, e);
            }
        }, Util.ioPool()));
    }

    private void track(CompletableFuture<?> future) {
        this.pendingIo.add(future);
        future.whenComplete((v, e) -> this.pendingIo.remove(future));
    }

    public void invalidate(UUID id) {
        this.delete(id);
    }

    /** Waits for queued writes/deletes so nothing is lost when the server shuts down. */
    public static void flushOnStop() {
        ServerCacheManager manager = instance;
        if (manager == null) return;
        try {
            CompletableFuture.allOf(manager.pendingIo.toArray(new CompletableFuture<?>[0]))
                    .orTimeout(10, TimeUnit.SECONDS).join();
        } catch (Exception e) {
            SableAssemblyCache.LOGGER.warn("[SableCache] Timed out waiting for cache I/O on shutdown", e);
        }
        manager.clear();
    }

    public void clear() {
        this.ram.clear();
    }
}
