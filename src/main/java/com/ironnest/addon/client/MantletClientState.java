package com.ironnest.addon.client;

import com.ironnest.addon.content.mantlet.MantletLink;
import com.ironnest.addon.content.mantlet.MantletPayloads;
import com.ironnest.addon.content.mantlet.MantletPhysics;
import com.ironnest.addon.content.mantlet.MantletSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side mirror of mounted mantlets plus wheel controls and hover state.
 */
public final class MantletClientState {

    private static final Map<UUID, MantletLink> LINKS = new LinkedHashMap<>();
    private static final MantletPhysics PHYSICS = new MantletPhysics();
    private static MantletLink hovered;

    private MantletClientState() {}

    public static void apply(List<MantletLink> links) {
        LINKS.clear();
        for (MantletLink link : links) LINKS.put(link.getId(), link);
        PHYSICS.clear();
        hovered = null;
    }

    public static List<MantletLink> links() {
        return new ArrayList<>(LINKS.values());
    }

    public static MantletPhysics physics() {
        return PHYSICS;
    }

    public static MantletLink hovered() {
        return hovered;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            LINKS.clear();
            PHYSICS.clear();
            hovered = null;
            return;
        }
        boolean holding = player.getMainHandItem().is(com.ironnest.addon.content.ModContent.MANTLET_RIVETER.get())
                || player.getOffhandItem().is(com.ironnest.addon.content.ModContent.MANTLET_RIVETER.get());
        if (!holding) {
            MantletSelection.clear(player);
            hovered = null;
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            hovered = null;
            return;
        }
        hovered = null;
        double best = 3.0;
        for (MantletLink link : LINKS.values()) {
            for (var p : link.turretPoints()) {
                var w = com.ironnest.addon.content.mantlet.MantletGeometry.toWorld(mc.level, p, 1.0F);
                if (w != null) {
                    double d = w.distanceTo(hit.getLocation());
                    if (d < best) {
                        best = d;
                        hovered = link;
                    }
                }
            }
        }
    }

    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || event.getScrollDeltaY() == 0) return;
        boolean holding = player.getMainHandItem().is(com.ironnest.addon.content.ModContent.MANTLET_RIVETER.get())
                || player.getOffhandItem().is(com.ironnest.addon.content.ModContent.MANTLET_RIVETER.get());
        if (!holding) return;

        if (net.minecraft.client.gui.screens.Screen.hasAltDown()) {
            // Manual +/-45 degree flange adjustment at the nearest selected / mounted point.
            float delta = event.getScrollDeltaY() > 0 ? 45.0F : -45.0F;
            MantletSelection selection = MantletSelection.get(player);
            if (!selection.isComplete()) {
                var points = selection.currentPoints();
                int index = Math.max(0, selection.nextIndex() - 1);
                if (index < points.length && points[index] != null) {
                    var p = points[index];
                    float next = Math.max(-45.0F, Math.min(45.0F, p.bevelDegrees() + delta));
                    points[index] = p.withBevel(next);
                    PacketDistributor.sendToServer(
                            new MantletPayloads.UpdatePayload(player.getUUID(), 3, index, delta));
                    event.setCanceled(true);
                }
            } else if (hovered != null) {
                int index = nearestPointIndex(mc.level, hovered, mc.hitResult instanceof BlockHitResult h ? h.getLocation() : player.position());
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new MantletPayloads.UpdatePayload(hovered.getId(), 2, index, delta));
                event.setCanceled(true);
            }
            return;
        }

        if (player.isShiftKeyDown() && hovered != null) {
            // Slack 1.0 .. 2.5 on the hovered mantlet.
            float delta = event.getScrollDeltaY() > 0 ? 0.1F : -0.1F;
            float next = Math.max(MantletLink.MIN_SLACK,
                    Math.min(MantletLink.MAX_SLACK, hovered.slack() + delta));
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                    new MantletPayloads.UpdatePayload(hovered.getId(), 0, 0, next));
            event.setCanceled(true);
        }
    }

    private static int nearestPointIndex(net.minecraft.world.level.Level level, MantletLink link, net.minecraft.world.phys.Vec3 click) {
        int best = 0;
        double dist = Double.MAX_VALUE;
        for (int i = 0; i < link.turretPoints().size(); i++) {
            var w = com.ironnest.addon.content.mantlet.MantletGeometry.toWorld(level, link.turretPoints().get(i), 1.0F);
            if (w != null && w.distanceToSqr(click) < dist) {
                dist = w.distanceToSqr(click);
                best = i;
            }
        }
        return best;
    }
}
