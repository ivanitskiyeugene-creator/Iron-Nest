package com.ironnest.addon.content.mantlet;

import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Single-block gun mantlet mount, placed directly inside the barrel / turret sub-level.
 *
 * <p>The block itself is the anchor: one end of the rendered canvas stays at the turret
 * ({@code -FACING * turretOffset}), the other stays on the barrel ({@code +FACING * barrelOffset}).
 * Both points live in the Sable sub-level's local grid and are transformed by its interpolated
 * render pose every frame, so the canvas follows turret traverse, barrel elevation and the
 * frequent disassembly/reassembly of the physical gun without any contour blocks or physics.
 */
public class MantletBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = net.minecraft.world.level.block.DirectionalBlock.FACING;

    private static final VoxelShape SHAPE = Shapes.create(new AABB(0.15, 0.15, 0.15, 0.85, 0.85, 0.85));

    public MantletBlock() {
        super(Properties.of()
                .mapColor(net.minecraft.world.level.material.MapColor.METAL)
                .strength(3.0F, 6.0F)
                .requiresCorrectToolForDrops()
                .sound(net.minecraft.world.level.block.SoundType.METAL));
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.UP));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        if (!level.isClientSide && placer instanceof net.minecraft.world.entity.player.Player player
                && level.getBlockEntity(pos) instanceof MantletBlockEntity be) {
            be.status(player, "chat.ironnest_addon.mantlet.placed",
                    state.getValue(FACING).getOpposite().getName(),
                    state.getValue(FACING).getName());
        }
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
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MantletBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof MantletBlockEntity be) {
            return be.onRightClick(player);
        }
        return InteractionResult.SUCCESS;
    }
}
