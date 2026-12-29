package com.ironnest.sablecache.cache;

import com.ironnest.sablecache.SableAssemblyCache;
import com.ironnest.sablecache.content.CacheAnchorBlock;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import dev.ryanhcode.sable.api.block.BlockSubLevelCollisionShape;
import dev.ryanhcode.sable.api.block.BlockWithSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.collider.SableCollisionContext;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.physics.impl.rapier.collider.PhysicsColliderBlockGetter;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderBakery;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Captures block positions, block-state signatures, mass properties and packed
 * voxel data on the first (uncached) assembly.
 *
 * <p>Rapier collider handles are session-local native IDs, so the cache stores
 * reproducible collider recipes instead of raw handles. Cached assembly still
 * uses Sable's normal collider update path; only the initial mass scan and BFS
 * are candidates for reuse. The moved anchor is discovered by its cacheId inside
 * the assembled sub-level rather than guessed from coordinates.
 */
public final class ColliderBakeryHelper {

    public record CaptureResult(CachedSubLevelData data, BlockPos anchorPos) {}

    private ColliderBakeryHelper() {}

    /** Called on the main server thread, after the sub-level has been assembled. */
    public static CaptureResult capture(ServerSubLevel subLevel, UUID cacheId) {
        ServerLevel plotLevel = subLevel.getLevel();

        LevelAccelerator accelerator = new LevelAccelerator(plotLevel);
        RapierVoxelColliderBakery bakery = new RapierVoxelColliderBakery(accelerator);

        Map<Integer, Integer> handleToPalette = new HashMap<>();
        List<CachedSubLevelData.ColliderRecipe> palette = new ArrayList<>();
        List<BlockPos> absolutePositions = new ArrayList<>();
        List<String> stateSignatures = new ArrayList<>();
        List<SectionPos> occupiedSections = new ArrayList<>();
        List<int[]> packedSections = new ArrayList<>();
        BlockPos foundAnchor = null;
        int chunkCount = 0;
        int sectionCount = 0;

        for (PlotChunkHolder holder : subLevel.getPlot().getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) continue;
            chunkCount++;

            // Block entities are the authoritative source for the anchor. Looking
            // them up directly also works while a section is being assembled.
            for (BlockPos blockEntityPos : chunk.getBlockEntitiesPos()) {
                if (plotLevel.getBlockEntity(blockEntityPos) instanceof CacheAnchorBlockEntity anchor
                        && cacheId.equals(anchor.getCacheId())) {
                    foundAnchor = blockEntityPos;
                }
            }

            for (int sectionIndex = 0; sectionIndex < chunk.getSectionsCount(); sectionIndex++) {
                LevelChunkSection section = chunk.getSection(sectionIndex);
                if (section == null || section.hasOnlyAir()) continue;
                sectionCount++;
                int sy = chunk.getSectionYFromSectionIndex(sectionIndex);

                SectionPos secPos = SectionPos.of(chunk.getPos(), sy);
                int[] packed = new int[4096];
                boolean anySolid = false;

                for (int bx = 0; bx < 16; bx++) {
                    for (int bz = 0; bz < 16; bz++) {
                        for (int by = 0; by < 16; by++) {
                            BlockState state = section.getBlockState(bx, by, bz);
                            if (state.isAir()) continue;
                            anySolid = true;

                            BlockPos plotPos = new BlockPos(
                                    secPos.minBlockX() + bx,
                                    secPos.minBlockY() + by,
                                    secPos.minBlockZ() + bz);
                            absolutePositions.add(plotPos);
                            stateSignatures.add(CacheAnchorBlock.signature(state));

                            if (state.getBlock() instanceof CacheAnchorBlock
                                    && plotLevel.getBlockEntity(plotPos) instanceof CacheAnchorBlockEntity anchor
                                    && cacheId.equals(anchor.getCacheId())) {
                                foundAnchor = plotPos;
                            }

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
                occupiedSections.add(secPos);
                packedSections.add(packed);
            }
        }

        if (foundAnchor == null) {
            throw new IllegalStateException("Cache anchor " + cacheId
                    + " not present in assembled sub-level " + subLevel.getUniqueId());
        }
        BlockPos anchorPos = foundAnchor;
        SableAssemblyCache.LOGGER.info(
                "[SableCache] Capture scan sub-level={} chunks={} sections={} blocks={} anchor={} id={}",
                subLevel.getUniqueId(), chunkCount, sectionCount, absolutePositions.size(), anchorPos, cacheId);

        int originSecX = SectionPos.blockToSectionCoord(anchorPos.getX());
        int originSecY = SectionPos.blockToSectionCoord(anchorPos.getY());
        int originSecZ = SectionPos.blockToSectionCoord(anchorPos.getZ());

        List<BlockPos> relativePositions = new ArrayList<>(absolutePositions.size());
        for (BlockPos p : absolutePositions) relativePositions.add(p.subtract(anchorPos));

        List<CachedSubLevelData.CachedSection> sections = new ArrayList<>(occupiedSections.size());
        for (int i = 0; i < occupiedSections.size(); i++) {
            SectionPos secPos = occupiedSections.get(i);
            sections.add(new CachedSubLevelData.CachedSection(
                    secPos.x() - originSecX, secPos.y() - originSecY, secPos.z() - originSecZ,
                    packedSections.get(i)));
        }

        MassData massData = subLevel.getSelfMassTracker();
        if (massData.isInvalid() || massData.getCenterOfMass() == null) {
            throw new IllegalStateException("Refusing to cache a sub-level with invalid mass");
        }
        Vector3dc com = massData.getCenterOfMass();
        Vector3d comOffset = com == null
                ? new Vector3d(0.0, 0.0, 0.0)
                : new Vector3d(com.x() - anchorPos.getX(), com.y() - anchorPos.getY(), com.z() - anchorPos.getZ());
        Matrix3d inertia = new Matrix3d(massData.getInertiaTensor());
        double mass = massData.getMass();

        return new CaptureResult(new CachedSubLevelData(relativePositions, mass,
                comOffset, inertia, palette, sections, stateSignatures), anchorPos);
    }

    /** Locates the anchor only by its persistent cacheId inside the assembled sub-level. */
    public static BlockPos findMovedAnchor(ServerSubLevel subLevel, UUID cacheId) {
        ServerLevel plotLevel = subLevel.getLevel();
        for (PlotChunkHolder holder : subLevel.getPlot().getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) continue;

            for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                if (plotLevel.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor
                        && cacheId.equals(anchor.getCacheId())) {
                    return pos;
                }
            }

            // Fallback for a block entity which has not been registered yet.
            for (int sectionIndex = 0; sectionIndex < chunk.getSectionsCount(); sectionIndex++) {
                LevelChunkSection section = chunk.getSection(sectionIndex);
                if (section == null || section.hasOnlyAir()) continue;
                int sy = chunk.getSectionYFromSectionIndex(sectionIndex);
                SectionPos secPos = SectionPos.of(chunk.getPos(), sy);
                for (int bx = 0; bx < 16; bx++) {
                    for (int bz = 0; bz < 16; bz++) {
                        for (int by = 0; by < 16; by++) {
                            if (!(section.getBlockState(bx, by, bz).getBlock() instanceof CacheAnchorBlock)) continue;
                            BlockPos pos = new BlockPos(
                                    secPos.minBlockX() + bx, secPos.minBlockY() + by, secPos.minBlockZ() + bz);
                            if (plotLevel.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor
                                    && cacheId.equals(anchor.getCacheId())) {
                                return pos;
                            }
                        }
                    }
                }
            }
        }
        return null;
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

}
