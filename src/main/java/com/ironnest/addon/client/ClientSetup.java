package com.ironnest.addon.client;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.ModContent;
import dev.letitwalk.client.CordRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Attaches Let It Walk's cord renderer to our decorative anchors. */
@EventBusSubscriber(modid = IronNested.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientSetup {

    private ClientSetup() {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModContent.CABLE_ANCHOR_BE.get(), ctx -> new CordRenderer(ctx));
    }
}
