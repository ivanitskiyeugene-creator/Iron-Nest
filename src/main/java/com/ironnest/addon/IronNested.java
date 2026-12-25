package com.ironnest.addon;

import com.ironnest.addon.content.ModContent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** Decorative cable anchors driven by Let It Walk's cord physics and renderer. */
@Mod(IronNested.MOD_ID)
public class IronNested {
    public static final String MOD_ID = "ironnest_addon";

    public IronNested(IEventBus modBus) {
        ModContent.register(modBus);
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
