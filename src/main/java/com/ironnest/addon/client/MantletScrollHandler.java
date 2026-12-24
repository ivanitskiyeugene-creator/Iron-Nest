package com.ironnest.addon.client;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletSpanPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.client.event.InputEvent;

/** Shift + mouse wheel over a mantlet block resizes the turret-to-barrel span. */
@EventBusSubscriber(modid = IronNested.MOD_ID, value = Dist.CLIENT)
public final class MantletScrollHandler {

    private MantletScrollHandler() {}

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (event.getScrollDeltaY() == 0.0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (!mc.player.isShiftKeyDown() || !(mc.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) return;
        if (!mc.level.getBlockState(hit.getBlockPos()).is(ModContent.MANTLET_BLOCK.get())) return;
        PacketDistributor.sendToServer(new MantletSpanPayload(hit.getBlockPos(),
                event.getScrollDeltaY() > 0 ? 1 : -1));
        event.setCanceled(true);
    }
}
