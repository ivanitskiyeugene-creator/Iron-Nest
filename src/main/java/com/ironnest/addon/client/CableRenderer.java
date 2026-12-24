package com.ironnest.addon.client;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.CableAnchorBlock;
import com.ironnest.addon.content.CableAnchorBlockEntity;
import com.ironnest.addon.content.CableAnchorRegistry;
import com.ironnest.addon.content.mantlet.MantletGeometry;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Renders bundled black industrial power cables in world space during AFTER_LEVEL.
 *
 * <p>Anchor block positions live in their Sable sub-level's local grid; they are transformed
 * into world space with that sub-level's interpolated render pose before driving the shared
 * Verlet chain. Without this transform cables dangle through unrelated geometry.
 */
@EventBusSubscriber(modid = IronNested.MOD_ID, value = Dist.CLIENT)
public final class CableRenderer {
    private static final ResourceLocation CABLE_TEXTURE = IronNested.rl("textures/entity/power_cable.png");
    private static final RenderType CABLE_TYPE = RenderType.entityCutoutNoCull(CABLE_TEXTURE);
    private static final int MIN_LIGHT = 0x3F3F3F;
    private static final double CORE_RADIUS = 0.030;

    private CableRenderer() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        long now = System.nanoTime();
        Vec3 camPos = event.getCamera().getPosition();

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(CABLE_TYPE);

        Set<UUID> activeLinks = new HashSet<>();
        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        for (CableAnchorBlockEntity anchor : CableAnchorRegistry.clientAnchors()) {
            if (!anchor.isRenderOwner()) continue;
            CableAnchorBlockEntity partner = CableAnchorRegistry.find(
                    level, anchor.getLinkSubLevelId(), anchor.getOtherPos());
            if (partner == null || !partner.isLinked()
                    || !anchor.getLinkId().equals(partner.getLinkId())) continue;

            Vec3 globalA = anchorWorldPos(level, anchor, partialTick);
            Vec3 globalB = anchorWorldPos(level, partner, partialTick);
            if (globalA == null || globalB == null || globalA.distanceTo(globalB) > 64.0) continue;

            activeLinks.add(anchor.getLinkId());
            Vec3[] chain = CablePhysicsManager.get(anchor.getLinkId()).update(globalA, globalB, now);
            int count = Math.min(CableAnchorBlockEntity.MAX_CABLES, anchor.getCableCount());
            drawBundle(level, poseStack.last(), consumer, chain, count, anchor.getLinkId());
        }

        poseStack.popPose();
        CablePhysicsManager.prune(activeLinks);
        buffers.endBatch(CABLE_TYPE);
    }

    /** Resolves an anchor's attachment point in world space using its Sable sub-level pose. */
    private static Vec3 anchorWorldPos(ClientLevel level, CableAnchorBlockEntity anchor, float partialTick) {
        UUID subLevelId = anchor.getLinkSubLevelId();
        Pose3dc pose = subLevelId == null ? null : MantletGeometry.poseFor(level, subLevelId, partialTick);
        if (subLevelId != null && pose == null) return null; // sub-level not loaded/removed: don't draw

        Direction facing = anchor.getBlockState().getValue(CableAnchorBlock.FACING);
        Vec3 localPos = Vec3.atCenterOf(anchor.getBlockPos())
                .add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.42));
        return pose == null ? localPos : pose.transformPosition(localPos);
    }

    private static int lightAt(ClientLevel level, Vec3 pos) {
        return Math.max(LevelRenderer.getLightColor(level, BlockPos.containing(pos)), MIN_LIGHT);
    }

    private static void drawBundle(ClientLevel level, PoseStack.Pose pose, VertexConsumer consumer,
                                   Vec3[] chain, int count, UUID linkId) {
        if (count <= 0 || chain.length < 2) return;

        Vec3 direction = chain[chain.length - 1].subtract(chain[0]);
        if (direction.lengthSqr() < 1e-8) return;
        direction = direction.normalize();
        Vec3 upRef = Math.abs(direction.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 side = direction.cross(upRef).normalize();
        Vec3 up = side.cross(direction).normalize();

        double seed = (linkId.getMostSignificantBits() & 0xFFFFL) * 0.0001;
        double center = (count - 1) * 0.5;

        for (int core = 0; core < count; core++) {
            double angle = (2.0 * Math.PI * core) / count + seed;
            double radius = 0.034 + (core % 2) * 0.006;
            Vec3 startOffset = side.scale(Math.cos(angle) * radius)
                    .add(up.scale(Math.sin(angle) * radius));
            Vec3 endOffset = side.scale(Math.cos(angle + 0.35) * radius)
                    .add(up.scale(Math.sin(angle + 0.35) * radius));
            double lengthBias = (core - center) * 0.025;
            float[] tint = coreTint(core);

            Vec3[] strand = new Vec3[chain.length];
            for (int i = 0; i < chain.length; i++) {
                double t = (double) i / (chain.length - 1);
                strand[i] = chain[i].add(startOffset.lerp(endOffset, t))
                        .add(up.scale(lengthBias * Math.sin(Math.PI * t)));
            }
            drawTube(level, pose, consumer, strand, tint);
        }
    }

    private static float[] coreTint(int core) {
        // Black insulated cores with only a faint charcoal/steel variation so the whole
        // bundle reads as black industrial rubber rather than coloured wires.
        float shade = 0.78F + (core % 3) * 0.06F;
        return new float[]{shade, shade, shade + 0.02F};
    }

    private static void drawTube(ClientLevel level, PoseStack.Pose pose, VertexConsumer consumer,
                                 Vec3[] points, float[] tint) {
        double vCoord = 0.0;
        for (int i = 0; i < points.length - 1; i++) {
            Vec3 p0 = points[i];
            Vec3 p1 = points[i + 1];
            Vec3 tangent = p1.subtract(p0);
            double segLen = tangent.length();
            if (segLen < 1e-8) continue;
            tangent = tangent.scale(1.0 / segLen);

            Vec3 upRef = Math.abs(tangent.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
            Vec3 u = tangent.cross(upRef).normalize().scale(CORE_RADIUS);
            Vec3 v = tangent.cross(u.normalize()).normalize().scale(CORE_RADIUS);

            Vec3[] ring0 = corners(p0, u, v);
            Vec3[] ring1 = corners(p1, u, v);
            int light = lightAt(level, p0.lerp(p1, 0.5));
            float v0 = (float) vCoord;
            float v1 = (float) (vCoord + segLen * 3.0);
            vCoord += segLen * 3.0;

            for (int side = 0; side < 4; side++) {
                int next = (side + 1) % 4;
                Vec3 n0 = ring0[side].subtract(p0).normalize();
                Vec3 n1 = ring0[next].subtract(p0).normalize();
                quad(pose, consumer, ring0[side], ring0[next], ring1[next], ring1[side],
                        n0, n1, n1, n0, side / 4.0f, (side + 1) / 4.0f, v0, v1, tint, light);
            }
        }
    }

    private static Vec3[] corners(Vec3 center, Vec3 u, Vec3 v) {
        return new Vec3[]{
                center.add(u).add(v),
                center.subtract(u).add(v),
                center.subtract(u).subtract(v),
                center.add(u).subtract(v)
        };
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer consumer,
                             Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                             Vec3 na, Vec3 nb, Vec3 nc, Vec3 nd,
                             float u0, float u1, float v0, float v1, float[] tint, int light) {
        vertex(pose, consumer, a, u0, v0, na, tint, light);
        vertex(pose, consumer, b, u1, v0, nb, tint, light);
        vertex(pose, consumer, c, u1, v1, nc, tint, light);
        vertex(pose, consumer, d, u0, v1, nd, tint, light);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer consumer, Vec3 pos,
                               float u, float v, Vec3 normal, float[] tint, int light) {
        consumer.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z)
                .setUv(u, v)
                .setColor(tint[0], tint[1], tint[2], 1.0f)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light);
    }
}
