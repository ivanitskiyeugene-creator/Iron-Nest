package com.ironnest.addon.content.mantlet;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;

/** Riveted industrial frame block used to draw the two mantlet contours. */
public class MantletFrameBlock extends Block implements EntityBlock {

    public MantletFrameBlock() {
        super(Properties.of()
                .mapColor(MapColor.METAL)
                .strength(2.5F, 4.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.METAL));
    }

    @Override
    public BlockEntity newBlockEntity(net.minecraft.core.BlockPos pos, BlockState state) {
        return new MantletFrameBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, net.minecraft.world.level.Level level,
                            net.minecraft.core.BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            if (level.getBlockEntity(pos) instanceof MantletFrameBlockEntity be) {
                be.setRemoved();
            }
            super.onRemove(state, level, pos, newState, movedByPiston);
        }
    }
}
