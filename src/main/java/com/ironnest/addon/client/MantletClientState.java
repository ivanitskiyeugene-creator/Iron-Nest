package com.ironnest.addon.client;

import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletGeometry;
import com.ironnest.addon.content.mantlet.MantletLink;
import com.ironnest.addon.content.mantlet.MantletPayloads;
import com.ironnest.addon.content.mantlet.MantletPhysics;
import com.ironnest.addon.content.mantlet.MantletPoint;
import com.ironnest.addon.content.mantlet.MantletSelection;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Position;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side mirror of mounted mantlets, the active Create-style ring selection, input
 * controls, and the selection HUD.
 */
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

    public static void setSelection(MantletSelection selection) {
        SELECTION = selection;
    }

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
            if (!SELECTION.isEmpty()) {
                SELECTION = new MantletSelection();
                PacketDistributor.sendToServer(MantletPayloads.ActionPayload.simple(3));
            }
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

    /** Exact fractional click converted into the containing Sable sub-level's local space. */
    public static boolean localTarget(Vec3 worldClick, Vec3 worldNormal,
                                      java.util.function.Consumer<LocalTarget> out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        SubLevel sub = Sable.HELPER.getContaining(mc.level, (Position) worldClick);
        UUID id = (sub == null || sub.isRemoved()) ? MantletPoint.WORLD_LEVEL : sub.getUniqueId();
        Pose3dc pose = MantletGeometry.poseFor(mc.level, id, 1.0F);
        Vec3 n = worldNormal.lengthSqr() < 1.0E-8 ? new Vec3(0, 1, 0) : worldNormal.normalize();
        Vec3 localPos = pose == null ? worldClick : pose.transformPositionInverse(worldClick);
        Vec3 localNormal = pose == null ? n : pose.transformNormalInverse(n).normalize();
        if (localNormal.lengthSqr() < 1.0E-8) localNormal = n;
        out.accept(new LocalTarget(id, localPos, localNormal));
        return true;
    }

    public record LocalTarget(UUID subLevelId, Vec3 localPos, Vec3 localNormal) {}

    /** Client-side right-click: send the exact selected block to the server. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()) return;
        Player player = (Player) event.getEntity();
        if (!holdingRiveter(player)) return;
        if (event.getHitVec().getType() != HitResult.Type.BLOCK) return;

        Vec3 click = event.getHitVec().getLocation();
        Vec3 normal = Vec3.atLowerCornerOf(event.getFace().getNormal());
        boolean applied = localTarget(click, normal, target -> {
            if (player.isShiftKeyDown()) {
                if (!SELECTION.isEmpty()) {
                    PacketDistributor.sendToServer(MantletPayloads.ActionPayload.simple(2));
                }
            } else {
                PacketDistributor.sendToServer(new MantletPayloads.ActionPayload(
                        0, target.localPos(), target.localNormal(), target.subLevelId(),
                        0, 0.0F, 0.0F));
            }
        });
        if (applied) {
            event.setUseBlock(TriState.FALSE);
            event.setUseItem(TriState.FALSE);
        }
    }

    public static void onKeyPress(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || !holdingRiveter(player)) return;
        if (event.getAction() != 1) return; // GLFW PRESS

        int key = event.getKey();
        if (key == 70 || key == 257) { // F / Enter: confirm current ring
            PacketDistributor.sendToServer(MantletPayloads.ActionPayload.simple(4));
        } else if (key == 82) { // R: reset selection
            PacketDistributor.sendToServer(MantletPayloads.ActionPayload.simple(3));
        } else if (key == 91 || key == 93) { // [ / ]: cycle selected point
            int delta = key == 93 ? 1 : -1;
            int next = SELECTION.selectedIndex() + delta;
            PacketDistributor.sendToServer(new MantletPayloads.ActionPayload(
                    5, Vec3.ZERO, new Vec3(0, 1, 0), MantletPoint.WORLD_LEVEL, next, 0.0F, 0.0F));
        } else if (key == 71) { // G: one-click Create-style ring around the hovered block
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                Vec3 normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
                localTarget(hit.getLocation(), normal, target ->
                        PacketDistributor.sendToServer(new MantletPayloads.ActionPayload(
                                1, target.localPos(), target.localNormal(), target.subLevelId(),
                                12, SELECTION.ringRadius(), 0.0F)));
            }
        } else if (key == 88 && hovered != null) { // X: remove hovered mounted mantlet
            PacketDistributor.sendToServer(new MantletPayloads.RemovePayload(hovered.getId()));
        }
    }

    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || event.getScrollDeltaY() == 0) return;
        if (!holdingRiveter(player)) return;

        boolean alt = Screen.hasAltDown();
        boolean ctrl = Screen.hasControlDown();
        if (alt) {
            MantletSelection.Stage stage = SELECTION.stage();
            if (stage == MantletSelection.Stage.TURRET || stage == MantletSelection.Stage.BARREL) {
                List<MantletPoint> points = SELECTION.currentPoints();
                if (points.isEmpty()) {
                    float radius = SELECTION.ringRadius() + (event.getScrollDeltaY() > 0 ? 0.25F : -0.25F);
                    PacketDistributor.sendToServer(new MantletPayloads.ActionPayload(
                            7, Vec3.ZERO, new Vec3(0, 1, 0), MantletPoint.WORLD_LEVEL,
                            0, radius, 0.0F));
                } else {
                    float offset = event.getScrollDeltaY() > 0 ? 0.05F : -0.05F;
                    float degrees = ctrl ? (event.getScrollDeltaY() > 0 ? 15.0F : -15.0F) : 0.0F;
                    if (!ctrl) offset = event.getScrollDeltaY() > 0 ? 0.05F : -0.05F;
                    else offset = 0.0F;
                    PacketDistributor.sendToServer(new MantletPayloads.ActionPayload(
                            6, Vec3.ZERO, new Vec3(0, 1, 0), MantletPoint.WORLD_LEVEL,
                            SELECTION.selectedIndex(), offset, degrees));
                }
                event.setCanceled(true);
            }
            return;
        }

        if (player.isShiftKeyDown() && hovered != null) {
            float delta = event.getScrollDeltaY() > 0 ? 0.1F : -0.1F;
            float next = Math.max(MantletLink.MIN_SLACK,
                    Math.min(MantletLink.MAX_SLACK, hovered.slack() + delta));
            PacketDistributor.sendToServer(
                    new MantletPayloads.UpdatePayload(hovered.getId(), 0, true, 0, next, 0.0F));
            event.setCanceled(true);
        }
    }

    /** Create-style compact HUD describing the current ring and point customisation. */
    public static void onRenderOverlay(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || !holdingRiveter(player)) return;
        if (SELECTION.stage() == MantletSelection.Stage.DONE) return;

        GuiGraphics g = event.getGuiGraphics();
        int x = 10;
        int y = 10;
        g.fill(x - 4, y - 4, x + 240, y + 84, 0xCC181512);
        g.fill(x - 4, y - 4, x + 240, y - 2, 0xFF9E6947);
        g.drawString(mc.font, Component.literal("MANTLET RIVETER  //  CREATE-STYLE RING"), x, y, 0xFFEB8C);
        MantletSelection.Stage stage = SELECTION.stage();
        List<MantletPoint> points = SELECTION.currentPoints();
        g.drawString(mc.font, Component.literal(
                stage == MantletSelection.Stage.TURRET ? "Ring 1/2: Turret embrasure" : "Ring 2/2: Gun barrel"),
                x, y + 14, 0xFFFFFFFF);
        g.drawString(mc.font, Component.literal(
                "Points: " + points.size() + "   Selected: " + (points.isEmpty() ? "-" : (SELECTION.selectedIndex() + 1))
                        + "   Radius: " + SELECTION.ringRadius()), x, y + 26, 0xFFD2C7B8);
        if (!points.isEmpty() && SELECTION.selectedIndex() < points.size()) {
            MantletPoint p = points.get(SELECTION.selectedIndex());
            g.drawString(mc.font, Component.literal(
                    String.format("Point shift: %+0.2f   Angle: %+0.0f deg", p.offset(), p.degrees())),
                    x, y + 38, 0xFFDCA446);
        }
        g.drawString(mc.font, Component.literal("RMB add block | G auto-ring | Enter/F confirm"), x, y + 52, 0xFF9A9A9A);
        g.drawString(mc.font, Component.literal("Alt+Wheel shift | Ctrl+Alt+Wheel angle | [ ] point"), x, y + 64, 0xFF9A9A9A);
    }
}
