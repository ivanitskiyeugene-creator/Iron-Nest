package com.ironnest.addon;

import com.ironnest.addon.client.CableRenderer;
import com.ironnest.addon.client.MantletClientState;
import com.ironnest.addon.client.MantletRenderer;
import com.ironnest.addon.content.CableAnchorRegistry;
import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletPayloads;
import com.ironnest.addon.content.mantlet.MantletRiveterItem;
import com.ironnest.addon.content.mantlet.MantletSelection;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@Mod(IronNested.MOD_ID)
public class IronNested {
    public static final String MOD_ID = "ironnest_addon";

    public IronNested(IEventBus modBus) {
        ModContent.register(modBus);

        modBus.addListener(this::commonSetup);
        modBus.addListener(this::registerPayloads);

        NeoForge.EVENT_BUS.addListener(CableRenderer::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(MantletRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(MantletClientState::onMouseScroll);
        NeoForge.EVENT_BUS.addListener(MantletClientState::onKeyPress);
        NeoForge.EVENT_BUS.addListener(MantletClientState::onClientTick);
        NeoForge.EVENT_BUS.addListener(MantletClientState::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(MantletClientState::onRenderOverlay);
        NeoForge.EVENT_BUS.addListener(this::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        MantletSelection.clearAll();
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        MantletPayloads.register(registrar);
    }

    /** Allows painting / washing a mounted mantlet while holding any vanilla dye or a sponge. */
    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide) return;
        ItemStack stack = event.getItemStack();
        int color;
        if (stack.is(Items.SPONGE) || stack.is(Items.WATER_BUCKET) || stack.is(Items.MILK_BUCKET)) {
            color = com.ironnest.addon.content.mantlet.MantletLink.DEFAULT_COLOR;
        } else {
            color = MantletRiveterItem.dyeColor(stack);
        }
        if (color < 0) return;
        InteractionResult result = MantletRiveterItem.paintAt(
                event.getLevel(), event.getHitVec().getLocation(), color);
        if (result.consumesAction()) {
            event.setUseBlock(TriState.FALSE);
            event.setUseItem(TriState.FALSE);
        }
    }

    private void onServerTick(ServerTickEvent.Post event) {
        // Periodically re-sync persisted mantlets so late-joining clients and
        // sub-level reassemblies stay in step without flooding the network.
        var server = event.getServer();
        if (server.getTickCount() % 100 == 0) {
            MantletPayloads.syncLevel(server.overworld());
        }
    }
}
