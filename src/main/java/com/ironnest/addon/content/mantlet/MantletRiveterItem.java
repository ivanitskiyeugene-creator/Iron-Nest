package com.ironnest.addon.content.mantlet;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Industrial pneumatic riveter for mounting canvas mantlets between two loops of
 * Mantlet Frame blocks. Also paints / washes / removes mounted mantlets.
 */
public class MantletRiveterItem extends Item {

    public MantletRiveterItem(Properties properties) {
        super(properties);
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
                    if (d < bestDist) { bestDist = d; best = link; }
                }
            }
            return best;
        }
        return null;
    }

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

    public static InteractionResult removeAt(Level level, Vec3 click) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            MantletLink link = nearestLink(level, click);
            if (link != null && data.remove(link.getId())) {
                MantletPayloads.syncLevel(level);
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }

    public static int dyeColor(ItemStack stack) {
        var dye = net.minecraft.world.item.DyeColor.getColor(stack);
        return dye != null ? 0xFF000000 | dye.getTextureDiffuseColor() : -1;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.ironnest_addon.mantlet_riveter")
                .withStyle(ChatFormatting.GRAY));
    }
}
