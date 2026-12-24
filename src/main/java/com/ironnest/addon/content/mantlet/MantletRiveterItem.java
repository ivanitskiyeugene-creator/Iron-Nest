package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.IronNested;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipContext;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;

import java.util.List;

/**
 * Right click selects 6 exact points on the turret embrasure contour (turret sub-level)
 * and 6 matching points on the gun barrel (barrel sub-level), saving fractional local
 * coordinates, face normals and the owning Sable sub-level UUID.
 *
 * Right click on a mounted mantlet with a vanilla dye paints it (default dark rubberized
 * canvas 0x2A2C2E); a sponge washes the paint off. Sneak + right click removes the mantlet.
 */
public class MantletRiveterItem extends Item {


    public MantletRiveterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;

        Vec3 click = context.getClickLocation();

        // Painting / washing / removal when holding dye, sponge, or sneaking with the riveter.
        if (player.isShiftKeyDown()) {
            return removeNearest(level, player, click);
        }
        ItemStack held = context.getItemInHand();
        if (held.is(Items.SPONGE)) {
            return paintNearest(level, player, click, MantletLink.DEFAULT_COLOR);
        }
        if (held.is(Items.WATER_BUCKET) || held.is(Items.MILK_BUCKET)) {
            return paintNearest(level, player, click, MantletLink.DEFAULT_COLOR);
        }
        int dye = dyeColor(held);
        if (dye >= 0) {
            return paintNearest(level, player, click, dye);
        }
        if (!held.is(this)) return InteractionResult.PASS;

        // Resolve the containing Sable sub-level from the clicked block position,
        // then store the exact fractional click location in that sub-level's local space.
        SubLevel subLevel = Sable.HELPER.getContaining(level, (net.minecraft.core.Position) new net.minecraft.core.Vec3i(
                (int) Math.floor(click.x()), (int) Math.floor(click.y()), (int) Math.floor(click.z())));
        if (subLevel == null || subLevel.isRemoved()) {
            player.displayClientMessage(Component.translatable("chat.ironnest_addon.mantlet.no_sublevel")
                    .withStyle(ChatFormatting.RED), false);
            return InteractionResult.FAIL;
        }

        Pose3dc pose = level.isClientSide
                ? MantletGeometry.poseFor(level, subLevel.getUniqueId(), 1.0F)
                : subLevel.lastPose();
        if (pose == null) return InteractionResult.FAIL;
        Vec3 localPos = pose.transformPositionInverse(click);
        Vec3 localNormal = pose.transformNormalInverse(
                Vec3.atLowerCornerOf(context.getHitResult().getDirection().getNormal())).normalize();

        MantletSelection selection = MantletSelection.get(player);
        boolean complete = selection.addPoint(player, subLevel.getUniqueId(), localPos, localNormal);
        if (level.isClientSide) return InteractionResult.SUCCESS;

        if (complete) {
            MantletLink link = selection.buildLink();
            selection.reset();
            if (link != null && !level.isClientSide() && level instanceof ServerLevel serverLevel) {
                MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
                data.put(link);
                MantletPayloads.syncLevel(level);
            }
        }
        return InteractionResult.SUCCESS;
    }

    private static MantletLink nearestLink(Level level, Vec3 click) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            MantletLink best = null;
            double bestDist = 4.0;
            for (MantletLink link : data.links()) {
                for (MantletPoint p : link.turretPoints()) {
                    Vec3 world = MantletGeometry.toWorld(level, p, 1.0F);
                    if (world == null) continue;
                    double d = world.distanceTo(click);
                    if (d < bestDist) {
                        bestDist = d;
                        best = link;
                    }
                }
            }
            return best;
        }
        return null;
    }

    private InteractionResult paintNearest(Level level, Player player, Vec3 click, int color) {
        return paintAt(level, click, color);
    }

    /** Paints the nearest mounted mantlet with a vanilla dye colour, or restores the canvas. */
    public static InteractionResult paintAt(Level level, Vec3 click, int color) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletLink link = nearestLink(level, click);
            if (link == null) return InteractionResult.PASS;
            link.setColor(color);
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            data.setDirty();
            MantletPayloads.syncLevel(level);
        }
        return InteractionResult.SUCCESS;
    }

    private InteractionResult removeNearest(Level level, Player player, Vec3 click) {
        return removeAt(level, click);
    }

    /** Removes the mantlet nearest to {@code click}. */
    public static InteractionResult removeAt(Level level, Vec3 click) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletLink link = nearestLink(level, click);
            if (link == null) return InteractionResult.PASS;
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            if (data.remove(link.getId())) MantletPayloads.syncLevel(level);
        }
        return InteractionResult.SUCCESS;
    }

    public static int dyeColor(ItemStack stack) {
        var dye = net.minecraft.world.item.DyeColor.getColor(stack);
        if (dye != null) {
            return 0xFF000000 | dye.getTextureDiffuseColor();
        }
        return -1;
    }


    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.ironnest_addon.mantlet_riveter")
                .withStyle(ChatFormatting.GRAY));
    }
}
