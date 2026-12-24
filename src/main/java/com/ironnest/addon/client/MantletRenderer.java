package com.ironnest.addon.client;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletGeometry;
import com.ironnest.addon.content.mantlet.MantletLink;
import com.ironnest.addon.content.mantlet.MantletPhysics;
import com.ironnest.addon.content.mantlet.MantletPoint;
import com.ironnest.addon.content.mantlet.MantletSelection;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/**
 * Draws the riveted industrial canvas mantlet and Create-style selection highlights:
 * glowing brass outlines on every selected block, dashed ring loops, per-point shift and
 * angle markers, and riveted 3D flanges on both rings.
 */
public final class MantletRenderer {

    private static final int MIN_LIGHT = 0x3F3F3F;
    private static final int HOLOGRAM_LIGHT = 0xE0E0E0;
    private static final int RING_SIDES = 8;
    private static final float RING_RADIUS = 0.09F;
    private static final float FLANGE_THICKNESS = 0.028F;
    private static final float OUTLINE_WIDTH = 0.028F;

    private static final RenderType CANVAS = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet.png"));
    private static final RenderType RIVET = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet_rivet.png"));
    private static final RenderType PREVIEW = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet_preview.png"));

    private MantletRenderer() {}

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null) return;
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 cam = event.getCamera().getPosition();
        PoseStack stack = event.getPoseStack();

        MultiBufferSource.BufferSource source = mc.renderBuffers().bufferSource();
        stack.pushPose();
        stack.translate(-cam.x(), -cam.y(), -cam.z());

        for (MantletLink link : MantletClientState.links()) {
            if (!link.isComplete()) continue;
            renderMantlet(level, link, partialTick, stack, source);
        }

        Player player = mc.player;
        if (player != null && (player.getMainHandItem().is(ModContent.MANTLET_RIVETER.get())
                || player.getOffhandItem().is(ModContent.MANTLET_RIVETER.get()))) {
            renderSelection(level, partialTick, stack, source);
        }

        source.endBatch(CANVAS);
        source.endBatch(RIVET);
        source.endBatch(PREVIEW);
        stack.popPose();
    }

    private static int lightAt(Level level, Vec3 pos) {
        return Math.max(LevelRenderer.getLightColor(level, BlockPos.containing(pos)), MIN_LIGHT);
    }

    private static Vec3 faceNormal(Vec3 a, Vec3 b, Vec3 c) {
        Vec3 n = b.subtract(a).cross(c.subtract(a));
        if (n.lengthSqr() < 1.0E-10) return new Vec3(0.0, 1.0, 0.0);
        return n.normalize();
    }

    private static void renderMantlet(Level level, MantletLink link, float partialTick,
                                      PoseStack stack, MultiBufferSource buffers) {
        Vec3[][] strands = MantletClientState.physics().nodes(level, link, partialTick);
        if (strands == null) return;

        int color = link.color();
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;

        VertexConsumer canvas = buffers.getBuffer(CANVAS);
        PoseStack.Pose pose = stack.last();
        int strandsCount = strands.length;

        for (int i = 0; i < strandsCount; i++) {
            int next = (i + 1) % strandsCount;
            Vec3[] a = strands[i];
            Vec3[] c = strands[next];
            for (int seg = 0; seg < MantletPhysics.NODES_PER_STRAND - 1; seg++) {
                double v0 = (double) seg / (MantletPhysics.NODES_PER_STRAND - 1);
                double v1 = (double) (seg + 1) / (MantletPhysics.NODES_PER_STRAND - 1);
                // Three columns per gore give a subtle taut pleat without wild folds.
                for (int cross = 0; cross < 3; cross++) {
                    double u0 = (double) cross / 3.0;
                    double u1 = (double) (cross + 1) / 3.0;
                    Vec3 p00 = gorePoint(a[seg], c[seg], u0, seg, i);
                    Vec3 p01 = gorePoint(a[seg], c[seg], u1, seg, i);
                    Vec3 p10 = gorePoint(a[seg + 1], c[seg + 1], u0, seg + 1, i);
                    Vec3 p11 = gorePoint(a[seg + 1], c[seg + 1], u1, seg + 1, i);
                    emitQuad(canvas, pose, p00, p01, p11, p10,
                            (float) (i / (double) strandsCount + u0 / strandsCount), (float) v0,
                            (float) (i / (double) strandsCount + u1 / strandsCount), (float) v1,
                            r, g, b, lightAt(level, p00.lerp(p11, 0.5)));
                }
            }
        }

        // Riveted flanges at every point of both rings, honouring custom offset and angle.
        VertexConsumer rivet = buffers.getBuffer(RIVET);
        emitRingFlanges(level, rivet, pose, link.turretPoints(), partialTick);
        emitRingFlanges(level, rivet, pose, link.barrelPoints(), partialTick);
    }

    private static void emitRingFlanges(Level level, VertexConsumer vc, PoseStack.Pose pose,
                                        List<MantletPoint> points, float partialTick) {
        for (MantletPoint p : points) {
            Vec3 world = MantletGeometry.toWorld(level, p, partialTick);
            if (world == null) continue;
            Vec3 normal = MantletGeometry.normalToWorld(level, p, partialTick);
            renderFlange(vc, pose, world, normal, p.degrees());
        }
    }

    /** Subtle pleat between adjacent canvas strands. */
    private static Vec3 gorePoint(Vec3 left, Vec3 right, double u, int seg, int strand) {
        Vec3 mid = left.lerp(right, u);
        double bulge = Math.sin(Math.PI * u) * Math.sin(Math.PI * (seg + 0.5) / MantletPhysics.NODES_PER_STRAND);
        Vec3 across = right.subtract(left);
        Vec3 radial = across.cross(new Vec3(0, 1, 0));
        if (radial.lengthSqr() < 1.0E-6) radial = across.cross(new Vec3(1, 0, 0));
        if (radial.lengthSqr() < 1.0E-6) return mid;
        return mid.add(radial.normalize().scale(bulge * (strand % 2 == 0 ? 0.035 : -0.02)));
    }

    private static void renderFlange(VertexConsumer vc, PoseStack.Pose pose, Vec3 pos,
                                     Vec3 worldNormal, float degrees) {
        Vec3 n = worldNormal.lengthSqr() < 1.0E-6 ? new Vec3(0, 1, 0) : worldNormal.normalize();
        Vec3 tangent = Math.abs(n.y) < 0.9 ? n.cross(new Vec3(0, 1, 0)).normalize()
                : n.cross(new Vec3(1, 0, 0)).normalize();
        Vec3 bitangent = n.cross(tangent).normalize();

        if (Math.abs(degrees) > 0.01F) {
            double rad = Math.toRadians(degrees);
            double c = Math.cos(rad);
            double s = Math.sin(rad);
            Vec3 tiltedN = n.scale(c).add(bitangent.scale(s)).normalize();
            bitangent = tiltedN.cross(tangent).normalize();
            n = tiltedN;
        }

        for (int k = 0; k < RING_SIDES; k++) {
            double a0 = 2.0 * Math.PI * k / RING_SIDES;
            double a1 = 2.0 * Math.PI * (k + 1) / RING_SIDES;
            Vec3 o0 = pos.add(tangent.scale(Math.cos(a0) * RING_RADIUS))
                    .add(bitangent.scale(Math.sin(a0) * RING_RADIUS));
            Vec3 o1 = pos.add(tangent.scale(Math.cos(a1) * RING_RADIUS))
                    .add(bitangent.scale(Math.sin(a1) * RING_RADIUS));
            Vec3 i0 = pos.add(tangent.scale(Math.cos(a0) * RING_RADIUS * 0.55))
                    .add(bitangent.scale(Math.sin(a0) * RING_RADIUS * 0.55));
            Vec3 i1 = pos.add(tangent.scale(Math.cos(a1) * RING_RADIUS * 0.55))
                    .add(bitangent.scale(Math.sin(a1) * RING_RADIUS * 0.55));
            Vec3 top0 = o0.add(n.scale(FLANGE_THICKNESS));
            Vec3 top1 = o1.add(n.scale(FLANGE_THICKNESS));
            Vec3 ti0 = i0.add(n.scale(FLANGE_THICKNESS * 1.4));
            Vec3 ti1 = i1.add(n.scale(FLANGE_THICKNESS * 1.4));
            emitQuad(vc, pose, ti0, ti1, top1, top0, 0.0F, 0.0F, 1.0F, 1.0F, 0.82F, 0.64F, 0.28F, HOLOGRAM_LIGHT);
            emitQuad(vc, pose, o0, o1, top1, top0, 0.0F, 0.0F, 1.0F, 1.0F, 0.45F, 0.36F, 0.22F, HOLOGRAM_LIGHT);
            Vec3 rivetPos = pos.add(tangent.scale(Math.cos((a0 + a1) * 0.5) * RING_RADIUS * 0.78))
                    .add(bitangent.scale(Math.sin((a0 + a1) * 0.5) * RING_RADIUS * 0.78))
                    .add(n.scale(FLANGE_THICKNESS * 1.5));
            emitDiamond(vc, pose, rivetPos, tangent, bitangent, n, 0.016F, 0.86F, 0.65F, 0.32F);
        }
    }

    private static void emitDiamond(VertexConsumer vc, PoseStack.Pose pose, Vec3 center,
                                    Vec3 tx, Vec3 ty, Vec3 n, double r, float cr, float cg, float cb) {
        Vec3 p0 = center.add(tx.scale(r));
        Vec3 p1 = center.add(ty.scale(r));
        Vec3 p2 = center.subtract(tx.scale(r));
        Vec3 p3 = center.subtract(ty.scale(r));
        Vec3 tip = center.add(n.scale(r * 0.8));
        emitTri(vc, pose, p0, p1, tip, cr, cg, cb);
        emitTri(vc, pose, p1, p2, tip, cr, cg, cb);
        emitTri(vc, pose, p2, p3, tip, cr, cg, cb);
        emitTri(vc, pose, p3, p0, tip, cr, cg, cb);
    }

    /** Draws glowing Create-style block outlines for every selected point and the ring loops. */
    private static void renderSelection(Level level, float partialTick,
                                        PoseStack stack, MultiBufferSource buffers) {
        MantletSelection sel = MantletClientState.selection();
        if (sel.stage() == MantletSelection.Stage.DONE) return;

        VertexConsumer vc = buffers.getBuffer(PREVIEW);
        PoseStack.Pose pose = stack.last();

        // Completed turret ring shown dimmer than the active ring.
        drawBlockOutlines(level, vc, pose, sel.turretPoints(), partialTick, false,
                sel.stage() == MantletSelection.Stage.TURRET ? sel.selectedIndex() : -1);
        drawRingLoop(level, vc, pose, sel.turretPoints(), partialTick, false);
        drawBlockOutlines(level, vc, pose, sel.barrelPoints(), partialTick, true,
                sel.stage() == MantletSelection.Stage.BARREL ? sel.selectedIndex() : -1);
        drawRingLoop(level, vc, pose, sel.barrelPoints(), partialTick, true);

        // Hovered block outline (target preview).
        Minecraft mc = Minecraft.getInstance();
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            Vec3 center = Vec3.atCenterOf(hit.getBlockPos());
            Vec3[] corners = boxCorners(center, OUTLINE_WIDTH * 0.5);
            drawBoxEdges(vc, pose, corners, 0.55F, 0.78F, 0.95F);
        }
    }

    private static void drawBlockOutlines(Level level, VertexConsumer vc, PoseStack.Pose pose,
                                          List<MantletPoint> points, float partialTick,
                                          boolean activeRing, int selectedIndex) {
        for (int i = 0; i < points.size(); i++) {
            MantletPoint p = points.get(i);
            Pose3dc subPose = p.isWorld() ? null : MantletGeometry.poseFor(level, p.subLevelId(), partialTick);
            if (!p.isWorld() && subPose == null) continue;
            Vec3 blockCenter = Vec3.atCenterOf(BlockPos.containing(p.localPos()));
            Vec3 worldCenter = subPose == null ? blockCenter : subPose.transformPosition(blockCenter);
            Vec3[] corners = posedBoxCorners(subPose, worldCenter, 0.5 + OUTLINE_WIDTH * 0.5);
            boolean selected = i == selectedIndex;
            float cr = selected ? 1.0F : (activeRing ? 0.86F : 0.55F);
            float cg = selected ? 0.92F : (activeRing ? 0.65F : 0.48F);
            float cb = selected ? 0.36F : (activeRing ? 0.28F : 0.26F);
            drawBoxEdges(vc, pose, corners, cr, cg, cb);

            // Point marker at the exact custom-shifted anchor position.
            Vec3 worldPoint = p.worldPos(subPose);
            Vec3 n = p.normal();
            if (subPose != null) {
                n = subPose.transformNormal(n);
                if (n.lengthSqr() > 1.0E-8) n = n.normalize();
            }
            Vec3 tx = Math.abs(n.y) < 0.9 ? n.cross(new Vec3(0, 1, 0)).normalize()
                    : n.cross(new Vec3(1, 0, 0)).normalize();
            Vec3 ty = n.cross(tx).normalize();
            emitDiamond(vc, pose, worldPoint.add(n.scale(0.03)), tx, ty, n,
                    selected ? 0.11 : 0.07, cr, cg, cb);
        }
    }

    private static void drawRingLoop(Level level, VertexConsumer vc, PoseStack.Pose pose,
                                     List<MantletPoint> points, float partialTick, boolean activeRing) {
        if (points.size() < 2) return;
        float cr = activeRing ? 0.92F : 0.55F;
        float cg = activeRing ? 0.66F : 0.48F;
        float cb = activeRing ? 0.26F : 0.26F;
        for (int i = 0; i < points.size(); i++) {
            MantletPoint a = points.get(i);
            MantletPoint b = points.get((i + 1) % points.size());
            Pose3dc pa = a.isWorld() ? null : MantletGeometry.poseFor(level, a.subLevelId(), partialTick);
            Pose3dc pb = b.isWorld() ? null : MantletGeometry.poseFor(level, b.subLevelId(), partialTick);
            if (!a.isWorld() && pa == null) continue;
            if (!b.isWorld() && pb == null) continue;
            emitLine(vc, pose, a.worldPos(pa), b.worldPos(pb), 0.015F, cr, cg, cb);
        }
    }

    private static Vec3[] boxCorners(Vec3 center, double half) {
        return new Vec3[]{
                center.add(-half, -half, -half), center.add(half, -half, -half),
                center.add(half, -half, half), center.add(-half, -half, half),
                center.add(-half, half, -half), center.add(half, half, -half),
                center.add(half, half, half), center.add(-half, half, half)
        };
    }

    private static Vec3[] posedBoxCorners(Pose3dc subPose, Vec3 worldCenter, double half) {
        if (subPose == null) return boxCorners(worldCenter, half);
        Vec3[] raw = boxCorners(Vec3.ZERO, half);
        Vec3[] out = new Vec3[8];
        for (int i = 0; i < 8; i++) out[i] = worldCenter.add(subPose.transformNormal(raw[i]));
        return out;
    }

    private static final int[][] BOX_EDGES = {
            {0,1},{1,2},{2,3},{3,0}, {4,5},{5,6},{6,7},{7,4}, {0,4},{1,5},{2,6},{3,7}
    };

    private static void drawBoxEdges(VertexConsumer vc, PoseStack.Pose pose, Vec3[] c,
                                     float cr, float cg, float cb) {
        for (int[] e : BOX_EDGES) emitLine(vc, pose, c[e[0]], c[e[1]], OUTLINE_WIDTH, cr, cg, cb);
    }

    private static void emitLine(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b,
                                 double width, float cr, float cg, float cb) {
        Vec3 dir = b.subtract(a);
        double len = dir.length();
        if (len < 1.0E-5) return;
        dir = dir.scale(1.0 / len);
        Vec3 ref = Math.abs(dir.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 u = dir.cross(ref).normalize().scale(width * 0.5);
        Vec3 v = dir.cross(u.normalize()).normalize().scale(width * 0.5);
        Vec3[] ringA = {a.add(u).add(v), a.subtract(u).add(v), a.subtract(u).subtract(v), a.add(u).subtract(v)};
        Vec3[] ringB = {b.add(u).add(v), b.subtract(u).add(v), b.subtract(u).subtract(v), b.add(u).subtract(v)};
        for (int s = 0; s < 4; s++) {
            int n = (s + 1) % 4;
            emitQuad(vc, pose, ringA[s], ringA[n], ringB[n], ringB[s],
                    0.0F, 0.0F, 1.0F, (float) Math.min(len * 2.0, 32.0F), cr, cg, cb, HOLOGRAM_LIGHT);
        }
    }

    private static void emitQuad(VertexConsumer vc, PoseStack.Pose pose,
                                 Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                                 float u0, float v0, float u1, float v1,
                                 float r, float g, float bl, int light) {
        Vec3 normal = faceNormal(a, b, c);
        emitVertex(vc, pose, a, u0, v0, normal, r, g, bl, light);
        emitVertex(vc, pose, b, u1, v0, normal, r, g, bl, light);
        emitVertex(vc, pose, c, u1, v1, normal, r, g, bl, light);
        emitVertex(vc, pose, d, u0, v1, normal, r, g, bl, light);
    }

    private static void emitTri(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, Vec3 c,
                                float r, float g, float bl) {
        Vec3 normal = faceNormal(a, b, c);
        emitVertex(vc, pose, a, 0.0F, 0.0F, normal, r, g, bl, HOLOGRAM_LIGHT);
        emitVertex(vc, pose, b, 1.0F, 0.0F, normal, r, g, bl, HOLOGRAM_LIGHT);
        emitVertex(vc, pose, c, 0.5F, 1.0F, normal, r, g, bl, HOLOGRAM_LIGHT);
    }

    private static void emitVertex(VertexConsumer vc, PoseStack.Pose pose, Vec3 p,
                                   float u, float v, Vec3 normal, float r, float g, float bl, int light) {
        vc.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
                .setColor(r, g, bl, 1.0F)
                .setUv(u, v)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light);
    }
}
