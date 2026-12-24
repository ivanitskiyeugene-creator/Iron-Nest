package com.ironnest.addon.client;

import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletGeometry;
import com.ironnest.addon.content.mantlet.MantletLink;
import com.ironnest.addon.content.mantlet.MantletPayloads;
import com.ironnest.addon.content.mantlet.MantletPhysics;
import com.ironnest.addon.content.mantlet.MantletPoint;
import com.ironnest.addon.content.mantlet.MantletSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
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

/** Client-side mirror of mounted mantlets, pending contour highlight and Shift+Wheel slack. */
public final class MantletClientState {

    private static final Map<UUID, MantletLink> LINKS = new LinkedHashMap<>();
    private static final MantletPhysics PHYSICS = new MantletPhysics();
    private static MantletSelection SELECTION = new MantletSelection();
    private static MantletLink hovered;

    private MantletClientState() {}

    public static void apply(List<MantletLink> links) {
        LINKS.clear();
        for (MantletLink link : links) LINKS.put(link.getId(), link);
        PHYSICS.clear();
        hovered = null;
    }

    public static List<MantletLink> links() { return new ArrayList<>(LINKS.values()); }
    public static MantletPhysics physics() { return PHYSICS; }
    public static MantletLink hovered() { return hovered; }
    public static MantletSelection selection() { return SELECTION; }

    public static void setSelection(MantletSelection selection) { SELECTION = selection; }

    private static boolean holdingRiveter(Player player) {
        return player.getMainHandItem().is(ModContent.MANTLET_RIVETER.get())
                || player.getOffhandItem().is(ModContent.MANTLET_RIVETER.get());
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            LINKS.clear();
            PHYSICS.clear();
            SELECTION = new MantletSelection();
            hovered = null;
            return;
        }
        if (!holdingRiveter(player)) {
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
            for (MantletPoint p : link.turretPoints()) {
                var w = MantletGeometry.toWorld(mc.level, p, 1.0F);
                if (w != null) {
                    double d = w.distanceTo(hit.getLocation());
                    if (d < best) { best = d; hovered = link; }
                }
            }
        }
    }

    /** Shift + Wheel over a mounted mantlet changes slack 1.0..2.5. */
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || event.getScrollDeltaY() == 0) return;
        if (!holdingRiveter(player) || !player.isShiftKeyDown() || hovered == null) return;
        float delta = event.getScrollDeltaY() > 0 ? 0.1F : -0.1F;
        float next = Math.max(MantletLink.MIN_SLACK,
                Math.min(MantletLink.MAX_SLACK, hovered.slack() + delta));
        PacketDistributor.sendToServer(new MantletPayloads.UpdatePayload(hovered.getId(), 0, next));
        event.setCanceled(true);
    }
}
