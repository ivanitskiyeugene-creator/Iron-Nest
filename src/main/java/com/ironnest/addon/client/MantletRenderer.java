package com.ironnest.addon.client;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.mantlet.MantletBlock;
import com.ironnest.addon.content.mantlet.MantletBlockEntity;
import com.ironnest.addon.content.mantlet.MantletBlockRegistry;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Renders a rigid, two-sided canvas sleeve between the turret point (-FACING) and the
 * barrel point (+FACING) of each placed {@link MantletBlockEntity}.
 *
 * <p>No gravity, inertia or collision: both endpoints are recomputed every frame from the
 * block's local position and the containing Sable sub-level's interpolated render pose,
 * so the mantlet follows the turret/barrel and survives gun disassembly/reassembly.
 */
@EventBusSubscriber(modid = IronNested.MOD_ID, value = Dist.CLIENT)
public final class MantletRenderer {
    private static final RenderType CANVAS = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet.png"));
    private static final RenderType RIVET = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet_rivet.png"));
    private static final int MIN_LIGHT = 0x3F3F3F;
    private static final int GORES = 12;

    private MantletRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 cam = event.getCamera().getPosition();
        PoseStack stack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer canvas = buffers.getBuffer(CANVAS);
        VertexConsumer rivet = buffers.getBuffer(RIVET);
        PoseStack.Pose pose = stack.last();

        stack.pushPose();
        stack.translate(-cam.x, -cam.y, -cam.z);

        for (MantletBlockEntity be : MantletBlockRegistry.clientMantlets()) {
            if (be.getLevel() == null || !be.getLevel().dimension().equals(level.dimension())) continue;
            Pose3dc subPose = MantletBlockRegistry.clientPoseAt(be, partialTick);
            if (be.subLevelId() != null && subPose == null) continue;

            Direction facing = be.getBlockState().getValue(MantletBlock.FACING);
            Vec3 axis = Vec3.atLowerCornerOf(facing.getNormal());
            Vec3 center = Vec3.atCenterOf(be.getBlockPos());
            Vec3 localA = center.add(axis.scale(-be.turretOffset()));
            Vec3 localB = center.add(axis.scale(be.barrelOffset()));
            Vec3 a = subPose == null ? localA : subPose.transformPosition(localA);
            Vec3 b = subPose == null ? localB : subPose.transformPosition(localB);
            if (a.distanceToSqr(b) < 1.0E-4) continue;

            int color = be.color();
            float r = ((color >> 16) & 0xFF) / 255.0F;
            float g = ((color >> 8) & 0xFF) / 255.0F;
            float bl = (color & 0xFF) / 255.0F;
            double radius = be.radius();

            renderSleeve(level, cam, canvas, rivet, pose, a, b, radius, r, g, bl);
        }

        stack.popPose();
        buffers.endBatch(CANVAS);
        buffers.endBatch(RIVET);
    }

    private static void renderSleeve(ClientLevel level, Vec3 cam, VertexConsumer canvas,
                                     VertexConsumer rivet, PoseStack.Pose pose,
                                     Vec3 a, Vec3 b, double radius,
                                     float r, float g, float bl) {
        Vec3 axis = b.subtract(a).normalize();
        Vec3 ref = Math.abs(axis.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 u = axis.cross(ref).normalize();
        Vec3 v = axis.cross(u).normalize();

        // Slight taper from the turret embrasure to the barrel, still fully rigid.
        double radiusA = radius * 1.12;
        double radiusB = radius * 0.88;
        int light = Math.max(LevelRenderer.getLightColor(level, BlockPos.containing(a.lerp(b, 0.5))), MIN_LIGHT);

        for (int i = 0; i < GORES; i++) {
            double t0 = 2.0 * Math.PI * i / GORES;
            double t1 = 2.0 * Math.PI * (i + 1) / GORES;
            Vec3 pA0 = ringPoint(a, u, v, t0, radiusA);
            Vec3 pA1 = ringPoint(a, u, v, t1, radiusA);
            Vec3 pB0 = ringPoint(b, u, v, t0, radiusB);
            Vec3 pB1 = ringPoint(b, u, v, t1, radiusB);
            // Tile the 16x16 cut limestone texture at Create's ~16 px/block texel density.
            float u0 = 3.0F * i / GORES;
            float u1 = 3.0F * (i + 1) / GORES;
            emitQuad(canvas, pose, cam, pA0, pA1, pB1, pB0, u0, 0.0F, u1, 4.0F, r, g, bl, light);

            // Riveted iron collars at both ends of the sleeve.
            Vec3 fA0 = ringPoint(a, u, v, t0, radiusA * 1.08);
            Vec3 fA1 = ringPoint(a, u, v, t1, radiusA * 1.08);
            Vec3 fB0 = ringPoint(b, u, v, t0, radiusB * 1.08);
            Vec3 fB1 = ringPoint(b, u, v, t1, radiusB * 1.08);
            emitQuad(rivet, pose, cam, fA0, fA1, pA1, pA0, u0, 0.0F, u1, 1.0F, 0.9F, 0.9F, 0.9F, light);
            emitQuad(rivet, pose, cam, pB0, pB1, fB1, fB0, u0, 0.0F, u1, 1.0F, 0.9F, 0.9F, 0.9F, light);
        }
    }

    private static Vec3 ringPoint(Vec3 center, Vec3 u, Vec3 v, double angle, double radius) {
        return center.add(u.scale(Math.cos(angle) * radius)).add(v.scale(Math.sin(angle) * radius));
    }

    private static void emitQuad(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam,
                                 Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                                 float u0, float v0, float u1, float v1,
                                 float r, float g, float bl, int light) {
        Vec3 normal = p1.subtract(p0).cross(p2.subtract(p0));
        if (normal.lengthSqr() < 1.0E-10) return;
        normal = normal.normalize();
        if (normal.dot(cam.subtract(p0.lerp(p2, 0.5))) < 0.0) normal = normal.scale(-1.0);
        vertex(vc, pose, p0, u0, v0, normal, r, g, bl, light);
        vertex(vc, pose, p1, u1, v0, normal, r, g, bl, light);
        vertex(vc, pose, p2, u1, v1, normal, r, g, bl, light);
        vertex(vc, pose, p3, u0, v1, normal, r, g, bl, light);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, Vec3 pos,
                               float u, float v, Vec3 normal, float r, float g, float bl, int light) {
        vc.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z)
                .setUv(u, v)
                .setColor(r, g, bl, 1.0F)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light);
    }
}
