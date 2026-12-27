package com.ironnest.sablecache.cache;

import com.ironnest.sablecache.SableAssemblyCache;
import dev.ryanhcode.sable.api.block.BlockSubLevelCollisionShape;
import dev.ryanhcode.sable.api.block.BlockWithSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.collider.SableCollisionContext;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.physics.impl.rapier.Rapier3D;
import dev.ryanhcode.sable.physics.impl.rapier.collider.PhysicsColliderBlockGetter;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderBakery;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Captures packed Rapier voxel section data on the first (uncached) assembly and
 * re-creates fresh native collider handles on subsequent cached assemblies.
 *
 * <p>Rapier collider handles are session-local native IDs, so the cache stores
 * reproducible collider recipes (friction/volume/restitution/boxes) + a palette
 * index per voxel instead of raw handles.
 */
public final class ColliderBakeryHelper {

    private ColliderBakeryHelper() {}

    private static Method sceneHandleMethod;
    private static Method addChunkMethod;

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            SableAssemblyCache.LOGGER.error("[SableCache] Sable Rapier API missing: {}.{}", owner.getName(), name, e);
            return null;
        }
    }

    /** Called on the main server thread, after the sublevel has been assembled. */
    public static CachedSubLevelData capture(ServerSubLevel subLevel, BlockPos worldAnchor) {
        ServerLevel plotLevel = subLevel.getLevel();
        ServerLevelPlot plot = subLevel.getPlot();
        BlockPos plotAnchor = plot.getCenterBlock();

        LevelAccelerator accelerator = new LevelAccelerator(plotLevel);
        RapierVoxelColliderBakery bakery = new RapierVoxelColliderBakery(accelerator);

        int originSecX = SectionPos.blockToSectionCoord(plotAnchor.getX());
        int originSecY = SectionPos.blockToSectionCoord(plotAnchor.getY());
        int originSecZ = SectionPos.blockToSectionCoord(plotAnchor.getZ());

        Map<Integer, Integer> handleToPalette = new HashMap<>();
        List<CachedSubLevelData.ColliderRecipe> palette = new ArrayList<>();
        List<CachedSubLevelData.CachedSection> sections = new ArrayList<>();
        List<BlockPos> relativePositions = new ArrayList<>();

        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) continue;
            for (int sy = plotLevel.getMinSection(); sy < plotLevel.getMaxSection(); sy++) {
                LevelChunkSection section = chunk.getSections()[chunk.getSectionIndex(sy)];
                if (section.hasOnlyAir()) continue;

                SectionPos secPos = SectionPos.of(chunk.getPos(), sy);
                int[] packed = new int[4096];
                boolean anySolid = false;

                for (int bx = 0; bx < 16; bx++) {
                    for (int bz = 0; bz < 16; bz++) {
                        for (int by = 0; by < 16; by++) {
                            BlockState state = section.getBlockState(bx, by, bz);
                            if (state.isAir()) continue;
                            anySolid = true;

                            BlockPos localPos = new BlockPos(
                                    secPos.minBlockX() + bx - plotAnchor.getX(),
                                    secPos.minBlockY() + by - plotAnchor.getY(),
                                    secPos.minBlockZ() + bz - plotAnchor.getZ());
                            relativePositions.add(localPos);

                            BlockPos plotPos = new BlockPos(
                                    secPos.minBlockX() + bx,
                                    secPos.minBlockY() + by,
                                    secPos.minBlockZ() + bz);
                            VoxelNeighborhoodState neighborhood = VoxelNeighborhoodState.getState(accelerator, plotPos, chunk);
                            RapierVoxelColliderData collider = bakery.getPhysicsDataForBlock(state);

                            int paletteIndex = 0;
                            if (collider != null) {
                                int handle = collider.handle();
                                Integer existing = handleToPalette.get(handle);
                                if (existing == null) {
                                    CachedSubLevelData.ColliderRecipe recipe = recipeFor(plotLevel, state, collider);
                                    existing = palette.size() + 1; // 0 = empty collider
                                    palette.add(recipe);
                                    handleToPalette.put(handle, existing);
                                }
                                paletteIndex = existing;
                            }
                            packed[bx + (bz << 4) + (by << 8)] =
                                    ((paletteIndex & 0xFFFF) << 16) | (neighborhood.byteRepresentation() & 0xFF);
                        }
                    }
                }
                if (!anySolid) continue;
                sections.add(new CachedSubLevelData.CachedSection(
                        secPos.x() - originSecX, secPos.y() - originSecY, secPos.z() - originSecZ, packed));
            }
        }

        MassData massData = subLevel.getMassTracker();
        Vector3dc com = massData.getCenterOfMass();
        Vector3d comOffset = com == null
                ? new Vector3d(0.0, 0.0, 0.0)
                : new Vector3d(com.x() - plotAnchor.getX(), com.y() - plotAnchor.getY(), com.z() - plotAnchor.getZ());
        Matrix3d inertia = new Matrix3d(massData.getInertiaTensor());
        double mass = massData.getMass();

        // worldAnchor is unused directly (positions are expressed relative to plotAnchor,
        // which maps 1:1 to worldAnchor under AssemblyTransform), kept for API clarity.
        if (worldAnchor == null) throw new IllegalArgumentException("anchor required");

        return new CachedSubLevelData(relativePositions, mass, comOffset, inertia, palette, sections);
    }

        private static CachedSubLevelData.ColliderRecipe recipeFor(ServerLevel level, BlockState state,
                                                                RapierVoxelColliderData collider) {
        boolean liquid = VoxelNeighborhoodState.isLiquid(state);
        double friction = PhysicsBlockPropertyHelper.getFriction(state);
        double volume = PhysicsBlockPropertyHelper.getVolume(state);
        double restitution = PhysicsBlockPropertyHelper.getRestitution(state);
        BlockSubLevelCollisionCallback callback = BlockWithSubLevelCollisionCallback.sable$getCallback(state);
        String callbackKey = callback == null ? null : callback.getClass().getName();

        List<Double> boxes = new ArrayList<>();
        if (!liquid) {
            VoxelShape shape;
            PhysicsColliderBlockGetter probe = new PhysicsColliderBlockGetter(new LevelAccelerator(level));
            probe.setup(state);
            if (state.getBlock() instanceof BlockSubLevelCollisionShape extension) {
                shape = extension.getSubLevelCollisionShape(probe, state);
            } else {
                shape = state.getCollisionShape(probe, BlockPos.ZERO, SableCollisionContext.get());
            }
            probe.setup(Blocks.AIR.defaultBlockState());
            shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
                boxes.add(Math.max(minX, 0.0)); boxes.add(Math.max(minY, 0.0)); boxes.add(Math.max(minZ, 0.0));
                boxes.add(Math.min(maxX, 1.0)); boxes.add(Math.min(maxY, 1.0)); boxes.add(Math.min(maxZ, 1.0));
            });
        }
        double[] boxArray = new double[boxes.size()];
        for (int i = 0; i < boxArray.length; i++) boxArray[i] = boxes.get(i);
        return new CachedSubLevelData.ColliderRecipe(friction, volume, restitution, liquid, callbackKey, boxArray);
    }

    /** Re-create native collider handles for a cached palette and rewrite packed section arrays. */
    public static Map<CachedSubLevelData.CachedSection, int[]> restoreSections(CachedSubLevelData data) {
        List<RapierVoxelColliderData> handles = new ArrayList<>(data.palette().size());
        for (CachedSubLevelData.ColliderRecipe recipe : data.palette()) {
            RapierVoxelColliderData entry = Rapier3D.createVoxelColliderEntry(
                    recipe.friction(), recipe.volume(), recipe.restitution(),
                    recipe.liquid(), resolveCallback(recipe.callbackKey()));
            double[] boxes = recipe.boxes();
            for (int i = 0; i + 5 < boxes.length; i += 6) {
                entry.addBox(new Vector3d(boxes[i], boxes[i + 1], boxes[i + 2]),
                        new Vector3d(boxes[i + 3], boxes[i + 4], boxes[i + 5]));
            }
            handles.add(entry);
        }

        Map<CachedSubLevelData.CachedSection, int[]> result = new HashMap<>();
        for (CachedSubLevelData.CachedSection section : data.sections()) {
            int[] packed = section.packed().clone();
            for (int i = 0; i < packed.length; i++) {
                int paletteIndex = (packed[i] >>> 16) & 0xFFFF;
                if (paletteIndex == 0) continue;
                if (paletteIndex > handles.size()) {
                    throw new IllegalStateException("Cache palette index out of bounds: " + paletteIndex);
                }
                int handle = handles.get(paletteIndex - 1).handle() + 1;
                packed[i] = (packed[i] & 0xFFFF) | (handle << 16);
            }
            result.put(section, packed);
        }
        return result;
    }

    private static BlockSubLevelCollisionCallback resolveCallback(String key) {
        if (key == null) return null;
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            BlockSubLevelCollisionCallback cb = BlockWithSubLevelCollisionCallback.sable$getCallback(state);
            if (cb != null && key.equals(cb.getClass().getName())) return cb;
        }
        SableAssemblyCache.LOGGER.warn("[SableCache] Could not resolve collision callback {}", key);
        return null;
    }

    /** Uploads one cached 16x16x16 section directly into the Rapier scene (no geometry re-scan). */
    public static void uploadSection(ServerLevel level, SectionPos sectionPos, int[] packed) {
        if (sceneHandleMethod == null) {
            sceneHandleMethod = findMethod(Rapier3D.class, "getSceneHandle", ServerLevel.class);
            addChunkMethod = findMethod(Rapier3D.class, "addChunk",
                    long.class, int.class, int.class, int.class, int[].class, boolean.class, int.class);
        }
        if (sceneHandleMethod == null || addChunkMethod == null) return;
        try {
            long sceneHandle = (Long) sceneHandleMethod.invoke(null, level);
            addChunkMethod.invoke(null, sceneHandle,
                    sectionPos.x(), sectionPos.y(), sectionPos.z(), packed, false, -1);
        } catch (ReflectiveOperationException e) {
            SableAssemblyCache.LOGGER.error("[SableCache] Failed to upload cached section {}", sectionPos, e);
        }
    }
}
