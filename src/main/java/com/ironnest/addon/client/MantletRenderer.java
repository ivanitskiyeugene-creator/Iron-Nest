package com.ironnest.addon.client;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.mantlet.MantletPhysics;
import com.ironnest.addon.content.mantlet.MantletGeometry;
import com.ironnest.addon.content.mantlet.MantletLink;
import com.ironnest.addon.content.mantlet.MantletPoint;
import com.ironnest.addon.content.mantlet.MantletSelection;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;


/**
 * Procedural 3D conical canvas mantlet, riveted 3D flanges with 0 / +/-45 degree bevel
 * tilt, and the subtle brass-tinted 1..6 preview + sight guide lines.
 */
public final class MantletRenderer {

    private static final int MIN_LIGHT = 0x3F3F3F;
    private static final int HOLOGRAM_LIGHT = 0xC0C0C0;
    private static final int RING_SIDES = 8;
    private static final float RING_RADIUS = 0.085F;
    private static final float FLANGE_THICKNESS = 0.032F;

    // RenderType expects a full resource path including "textures/" and ".png".
    private static final RenderType CANVAS = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet.png"));
    private static final RenderType RIVET = RenderType.entityCutoutNoCull(
            IronNested.rl("textures/entity/gun_mantlet_rivet.png"));
    private static final RenderType HOLOGRAM = RenderType.entityCutoutNoCull(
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
        if (player != null && isHoldingRiveter(player)) {
            renderSelection(level, player, partialTick, stack, source);
        }

        source.endBatch(CANVAS);
        source.endBatch(RIVET);
        source.endBatch(HOLOGRAM);
        stack.popPose();
    }

    private static boolean isHoldingRiveter(Player player) {
        return player.getMainHandItem().is(com.ironnest.addon.content.ModContent.MANTLET_RIVETER.get())
                || player.getOffhandItem().is(com.ironnest.addon.content.ModContent.MANTLET_RIVETER.get());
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

        // Six radial canvas gores, each with large longitudinal folds, joined into a
        // continuous conical sleeve between the turret embrasure and the gun barrel.
        VertexConsumer canvas = buffers.getBuffer(CANVAS);
        PoseStack.Pose pose = stack.last();
        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            int next = (i + 1) % MantletLink.POINT_COUNT;
            Vec3[] a = strands[i];
            Vec3[] c = strands[next];
            for (int seg = 0; seg < MantletPhysics.NODES_PER_STRAND - 1; seg++) {
                double v0 = (double) seg / (MantletPhysics.NODES_PER_STRAND - 1);
                double v1 = (double) (seg + 1) / (MantletPhysics.NODES_PER_STRAND - 1);
                for (int cross = 0; cross < 3; cross++) {
                    double u0 = (double) cross / 3.0;
                    double u1 = (double) (cross + 1) / 3.0;
                    Vec3 p00 = foldPoint(a[seg], c[seg], u0, seg, i);
                    Vec3 p01 = foldPoint(a[seg], c[seg], u1, seg, i);
                    Vec3 p10 = foldPoint(a[seg + 1], c[seg + 1], u0, seg + 1, i);
                    Vec3 p11 = foldPoint(a[seg + 1], c[seg + 1], u1, seg + 1, i);
                    emitQuad(level, canvas, pose, p00, p01, p11, p10,
                            (float) (i / 6.0 + u0 * (1.0 / 6.0)), (float) v0,
                            (float) (i / 6.0 + u1 * (1.0 / 6.0)), (float) v1, r, g, b);
                }
            }
        }

        // Twelve riveted 3D flanges / collars flush with each surface tilt.
        VertexConsumer rivet = buffers.getBuffer(RIVET);
        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            MantletPoint tp = link.turretPoints().get(i);
            MantletPoint bp = link.barrelPoints().get(i);
            Vec3 tw = MantletGeometry.toWorld(level, tp, partialTick);
            Vec3 bw = MantletGeometry.toWorld(level, bp, partialTick);
            if (tw == null || bw == null) continue;
            renderFlange(level, rivet, pose, tw,
                    MantletGeometry.normalToWorld(level, tp, partialTick), tp.bevelDegrees());
            renderFlange(level, rivet, pose, bw,
                    MantletGeometry.normalToWorld(level, bp, partialTick), bp.bevelDegrees());
        }
    }

    /** Large longitudinal folds across each gore (radial bulge alternating by strand). */
    private static Vec3 foldPoint(Vec3 left, Vec3 right, double u, int seg, int strand) {
        double bulge = Math.sin(Math.PI * u) * Math.sin(Math.PI * (seg + 0.5) / MantletPhysics.NODES_PER_STRAND);
        double amplitude = (strand % 2 == 0 ? 0.055 : -0.035) * (0.4 + 0.6 * Math.sin(Math.PI * u));
        Vec3 mid = left.lerp(right, u);
        Vec3 radial = right.subtract(left).cross(new Vec3(0, 1, 0));
        if (radial.lengthSqr() < 1.0E-6) radial = right.subtract(left).cross(new Vec3(1, 0, 0));
        return mid.add(radial.normalize().scale(bulge * amplitude));
    }

    private static void renderFlange(Level level, VertexConsumer vc, PoseStack.Pose pose, Vec3 pos,
                                     Vec3 worldNormal, float bevelDegrees) {
        Vec3 n = (worldNormal.lengthSqr() < 1.0E-6) ? new Vec3(0, 1, 0) : worldNormal.normalize();
        Vec3 tangent = Math.abs(n.y) < 0.9 ? n.cross(new Vec3(0, 1, 0)).normalize()
                : n.cross(new Vec3(1, 0, 0)).normalize();
        Vec3 bitangent = n.cross(tangent).normalize();

        // Manual +/-45 degree tilt around the tangent, on top of the face normal alignment.
        if (Math.abs(bevelDegrees) > 0.01F) {
            double rad = Math.toRadians(bevelDegrees);
            double c = Math.cos(rad);
            double s = Math.sin(rad);
            Vec3 tiltedN = n.scale(c).add(bitangent.scale(s)).normalize();
            bitangent = tiltedN.cross(tangent).normalize();
            n = tiltedN;
        }

        // Outer riveted collar: an 8-sided extruded ring sitting flush on the surface.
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
            // Front face of the collar.
            emitQuad(level, vc, pose, ti0, ti1, top1, top0, 0.0F, 0.0F, 1.0F, 1.0F, 0.78F, 0.79F, 0.80F);
            // Outer rim of the collar.
            emitQuad(level, vc, pose, o0, o1, top1, top0, 0.0F, 0.0F, 1.0F, 1.0F, 0.55F, 0.56F, 0.58F);
            // Rivet head sitting on each collar segment.
            Vec3 rivetPos = pos.add(tangent.scale(Math.cos((a0 + a1) * 0.5) * RING_RADIUS * 0.78))
                    .add(bitangent.scale(Math.sin((a0 + a1) * 0.5) * RING_RADIUS * 0.78))
                    .add(n.scale(FLANGE_THICKNESS * 1.5));
            emitSmallDiamond(level, vc, pose, rivetPos, tangent, bitangent, n, 0.018F, false);
        }
    }

    private static void emitSmallDiamond(Level level, VertexConsumer vc, PoseStack.Pose pose, Vec3 center,
                                         Vec3 tx, Vec3 ty, Vec3 n, double r, boolean hologram) {
        Vec3 p0 = center.add(tx.scale(r));
        Vec3 p1 = center.add(ty.scale(r));
        Vec3 p2 = center.subtract(tx.scale(r));
        Vec3 p3 = center.subtract(ty.scale(r));
        Vec3 tip = center.add(n.scale(r * 0.8));
        emitTri(level, vc, pose, p0, p1, tip, 0.88F, 0.86F, 0.82F, hologram);
        emitTri(level, vc, pose, p1, p2, tip, 0.88F, 0.86F, 0.82F, hologram);
        emitTri(level, vc, pose, p2, p3, tip, 0.88F, 0.86F, 0.82F, hologram);
        emitTri(level, vc, pose, p3, p0, tip, 0.88F, 0.86F, 0.82F, hologram);
    }

    private static void renderSelection(Level level, Player player, float partialTick,
                                        PoseStack stack, MultiBufferSource buffers) {
        MantletSelection selection = MantletSelection.get(player);
        VertexConsumer vc = buffers.getBuffer(HOLOGRAM);
        PoseStack.Pose pose = stack.last();
        Vec3 eye = player.getEyePosition(partialTick).add(player.getViewVector(partialTick).scale(12.0));

        for (int stage = 0; stage < 2; stage++) {
            MantletPoint[] points = stage == 0 ? selection.turretPoints() : selection.barrelPoints();
            for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
                MantletPoint p = points[i];
                if (p == null) continue;
                Vec3 w = MantletGeometry.toWorld(level, p, partialTick);
                if (w == null) continue;
                Vec3 n = MantletGeometry.normalToWorld(level, p, partialTick);
                // Highlight set point as a small brass-blueprint marker oriented to its face.
                Vec3 tx = Math.abs(n.y) < 0.9 ? n.cross(new Vec3(0, 1, 0)).normalize()
                        : n.cross(new Vec3(1, 0, 0)).normalize();
                Vec3 ty = n.cross(tx).normalize();
                Vec3 off = n.scale(0.04);
                emitSmallDiamond(level, vc, pose, w.add(off), tx, ty, n, 0.06, true);
                emitHoloLine(level, vc, pose, w.add(off), eye, 0.78F, 0.60F, 0.30F);
            }
        }

        // Next-point reticle on the block under the crosshair, plus sight guide.
        if (!selection.isComplete() && Minecraft.getInstance().hitResult != null
                && Minecraft.getInstance().hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            Vec3 target = Minecraft.getInstance().hitResult.getLocation();
            Vec3 tx = new Vec3(1, 0, 0);
            Vec3 ty = new Vec3(0, 0, 1);
            emitSmallDiamond(level, vc, pose, target, tx, ty, new Vec3(0, 1, 0), 0.08, true);
            emitHoloLine(level, vc, pose, target, eye, 0.82F, 0.64F, 0.34F);
        }
    }

    private static void emitHoloLine(Level level, VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b,
                                     float r, float g, float bl) {
        Vec3 dir = b.subtract(a);
        double len = dir.length();
        if (len < 1.0E-4) return;
        dir = dir.scale(1.0 / len);
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1.0E-5) side = dir.cross(new Vec3(1, 0, 0));
        side = side.normalize().scale(0.008);
        Vec3 p0 = a.add(side);
        Vec3 p1 = a.subtract(side);
        Vec3 p2 = b.subtract(side);
        Vec3 p3 = b.add(side);
        emitQuad(level, vc, pose, p0, p1, p2, p3, 0.0F, 0.0F, 1.0F, (float) Math.min(len, 16.0F),
                r, g, bl, true);
    }

    private static void emitQuad(Level level, VertexConsumer vc, PoseStack.Pose pose,
                                 Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                                 float u0, float v0, float u1, float v1,
                                 float r, float g, float bl) {
        emitQuad(level, vc, pose, a, b, c, d, u0, v0, u1, v1, r, g, bl, false);
    }

    private static void emitQuad(Level level, VertexConsumer vc, PoseStack.Pose pose,
                                 Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                                 float u0, float v0, float u1, float v1,
                                 float r, float g, float bl, boolean hologram) {
        Vec3 normal = faceNormal(a, b, c);
        int light = hologram ? HOLOGRAM_LIGHT : lightAt(level, a.lerp(c, 0.5));
        emitVertex(vc, pose, a, u0, v0, normal, r, g, bl, light);
        emitVertex(vc, pose, b, u1, v0, normal, r, g, bl, light);
        emitVertex(vc, pose, c, u1, v1, normal, r, g, bl, light);
        emitVertex(vc, pose, d, u0, v1, normal, r, g, bl, light);
    }

    private static void emitTri(Level level, VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, Vec3 c,
                                float r, float g, float bl, boolean hologram) {
        Vec3 normal = faceNormal(a, b, c);
        int light = hologram ? HOLOGRAM_LIGHT : lightAt(level, a);
        emitVertex(vc, pose, a, 0.0F, 0.0F, normal, r, g, bl, light);
        emitVertex(vc, pose, b, 1.0F, 0.0F, normal, r, g, bl, light);
        emitVertex(vc, pose, c, 0.5F, 1.0F, normal, r, g, bl, light);
    }

    private static void emitVertex(VertexConsumer vc, PoseStack.Pose pose, Vec3 p,
                                   float u, float v, Vec3 normal, float r, float g, float bl, int light) {
        // Minecraft 1.21.1 fluent VertexConsumer: addVertex starts a vertex, setters
        // fill its attributes and the next addVertex / buffer upload finalises it.
        vc.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
                .setColor(r, g, bl, 1.0F)
                .setUv(u, v)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light);
    }
}
