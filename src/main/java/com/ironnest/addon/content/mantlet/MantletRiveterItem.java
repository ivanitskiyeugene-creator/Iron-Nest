package com.ironnest.addon.content.mantlet;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Create-style mantlet riveter.
 *
 * <p>Ring point selection is performed through {@link MantletPayloads.ActionPayload} so the
 * client's block highlights and the server's selection stay in lockstep. This item handles
 * dye painting, sponge washing and sneak-removal of mounted mantlets.
 */
public class MantletRiveterItem extends Item {

    public MantletRiveterItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null || level.isClientSide) return InteractionResult.PASS;

        Vec3 click = context.getClickLocation();
        ItemStack held = context.getItemInHand();

        if (player.isShiftKeyDown()) {
            return removeNearest(level, player, click);
        }
        if (held.is(Items.SPONGE) || held.is(Items.WATER_BUCKET) || held.is(Items.MILK_BUCKET)) {
            return paintAt(level, click, MantletLink.DEFAULT_COLOR);
        }
        int dye = dyeColor(held);
        if (dye >= 0) return paintAt(level, click, dye);
        return InteractionResult.PASS;
    }

    private static MantletLink nearestLink(Level level, Vec3 click) {
        if (level instanceof ServerLevel serverLevel) {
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

    /** Paints the nearest mounted mantlet with a vanilla dye colour, or restores the canvas. */
    public static InteractionResult paintAt(Level level, Vec3 click, int color) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel serverLevel) {
            MantletLink link = nearestLink(level, click);
            if (link == null) return InteractionResult.PASS;
            link.setColor(color);
            serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME).setDirty();
            MantletPayloads.syncLevel(level);
        }
        return InteractionResult.SUCCESS;
    }

    /** Removes the mantlet nearest to {@code click}. */
    public static InteractionResult removeAt(Level level, Vec3 click) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            MantletLink link = nearestLink(level, click);
            if (link != null && data.remove(link.getId())) MantletPayloads.syncLevel(level);
        }
        return InteractionResult.SUCCESS;
    }

    private InteractionResult removeNearest(Level level, Player player, Vec3 click) {
        return removeAt(level, click);
    }

    public static int dyeColor(ItemStack stack) {
        var dye = net.minecraft.world.item.DyeColor.getColor(stack);
        if (dye != null) return 0xFF000000 | dye.getTextureDiffuseColor();
        return -1;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.ironnest_addon.mantlet_riveter")
                .withStyle(ChatFormatting.GRAY));
    }
}
