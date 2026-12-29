package com.ironnest.sablecache.content;

import com.ironnest.sablecache.cache.AssemblyContext;
import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.ServerCacheManager;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Anchor for caching Sable sub-level assembly data. Place anywhere inside the
 * structure (before or after assembly); the first assembly populates the cache.
 */
public class CacheAnchorBlock extends Block implements EntityBlock {

    public static final BooleanProperty CACHED = BooleanProperty.create("cached");

    private static final VoxelShape SHAPE = Shapes.box(0.125, 0.125, 0.125, 0.875, 0.875, 0.875);
    public static final Component INVALIDATED_MESSAGE =
            Component.literal("[SableCache] Cache invalidated. Will rebuild on next assembly.")
                    .withStyle(ChatFormatting.YELLOW);

    /** Returns a stable signature which ignores the cache's own validity flag. */
    public static String signature(BlockState state) {
        if (state.getBlock() instanceof CacheAnchorBlock) {
            return state.setValue(CACHED, false).toString();
        }
        return state.toString();
    }

    public CacheAnchorBlock() {
        super(Properties.of()
                .mapColor(net.minecraft.world.level.material.MapColor.METAL)
                // Explosion-proof, but mineable with a pickaxe at normal speed.
                .strength(3.5f, 3600000.0F)
                .requiresCorrectToolForDrops()
                .sound(net.minecraft.world.level.block.SoundType.METAL));
        this.registerDefaultState(this.stateDefinition.any().setValue(CACHED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CACHED);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState();
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CacheAnchorBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos,
                           BlockState oldState, boolean isMoving) {
        super.onPlace(state, level, pos, oldState, isMoving);
        if (!level.isClientSide && !isMoving && !AssemblyContext.isCacheAssemblyActive()
                && level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor
                && level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            AnchorRegistry.registerAnchor(serverLevel, anchor.getBlockPos());
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor) {
            ServerCacheManager cache = ServerCacheManager.get(level);
            cache.invalidate(anchor.getCacheId());
            net.minecraft.server.level.ServerLevel serverLevel = (net.minecraft.server.level.ServerLevel) level;
            AnchorRegistry.unregister(serverLevel, pos);
            anchor.setValid(false);
            AnchorRegistry.registerAnchor(serverLevel, pos);
            player.displayClientMessage(INVALIDATED_MESSAGE, true);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (state.getBlock() == newState.getBlock()) {
            super.onRemove(state, level, pos, newState, isMoving);
            return;
        }
        // Sable moves the anchor by removing the old block and creating a new
        // one with the same cacheId. That is a relocation, not destruction.
        if (isMoving || AssemblyContext.isCacheAssemblyActive()) {
            super.onRemove(state, level, pos, newState, isMoving);
            return;
        }
        UUID removedId = null;
        if (!level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof CacheAnchorBlockEntity anchor) {
                removedId = anchor.getCacheId();
            } else if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                removedId = AnchorRegistry.cacheIdAt(serverLevel, pos);
            }
        }
        super.onRemove(state, level, pos, newState, isMoving);
        if (removedId != null) {
            ServerCacheManager.get(level).delete(removedId);
            AnchorRegistry.unregister(removedId);
        }
    }
}
