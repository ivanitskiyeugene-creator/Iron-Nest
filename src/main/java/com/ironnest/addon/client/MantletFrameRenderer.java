package com.ironnest.addon.client;

import com.ironnest.addon.content.mantlet.MantletFrameBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;

/** Renders the Copycat-style block inserted into a Mantlet Frame's central aperture. */
public final class MantletFrameRenderer implements BlockEntityRenderer<MantletFrameBlockEntity> {

    public MantletFrameRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(MantletFrameBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        BlockState copied = be.getCopiedState();
        if (copied == null || copied.isAir()) return;
        pose.pushPose();
        pose.translate(be.getBlockPos().getX() + 0.5, be.getBlockPos().getY() + 0.5, be.getBlockPos().getZ() + 0.5);
        pose.scale(0.72F, 0.72F, 0.72F);
        pose.translate(-0.5, -0.5, -0.5);
        Minecraft.getInstance().getBlockRenderer()
                .renderSingleBlock(copied, pose, buffers, packedLight, packedOverlay);
        pose.popPose();
    }
}
