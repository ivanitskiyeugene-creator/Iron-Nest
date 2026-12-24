package com.ironnest.addon;

import com.ironnest.addon.client.CableRenderer;
import com.ironnest.addon.client.MantletRenderer;
import com.ironnest.addon.client.MantletScrollHandler;
import com.ironnest.addon.content.CableAnchorRegistry;
import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletBlock;
import com.ironnest.addon.content.mantlet.MantletBlockEntity;
import com.ironnest.addon.content.mantlet.MantletSpanPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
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
        NeoForge.EVENT_BUS.addListener(MantletScrollHandler::onScroll);
        NeoForge.EVENT_BUS.addListener(this::onRightClickBlock);
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        CableAnchorRegistry.clearClient();
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(MantletSpanPayload.TYPE, MantletSpanPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> payload.handle(context)));
    }

    /**
     * Dye / sponge recolours the single-block mantlet.
     * Cable anchors and mantlet blocks handle their own right-click via {@code useWithoutItem}.
     */
    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        var player = event.getEntity();
        BlockPos pos = event.getPos();
        ItemStack stack = event.getItemStack();
        BlockEntity be = level.getBlockEntity(pos);
        Level blockLevel = be != null && be.getLevel() != null ? be.getLevel() : level;
        boolean isMantlet = level.getBlockState(pos).is(ModContent.MANTLET_BLOCK.get())
                || blockLevel.getBlockState(pos).is(ModContent.MANTLET_BLOCK.get());

        int color = stack.is(Items.SPONGE) || stack.is(Items.WATER_BUCKET) || stack.is(Items.MILK_BUCKET)
                ? -1 : dyeColor(stack);
        if (isMantlet && color >= -1 && !stack.isEmpty()
                && (color >= 0 || stack.is(Items.SPONGE) || stack.is(Items.WATER_BUCKET)
                    || stack.is(Items.MILK_BUCKET))) {
            if (blockLevel.getBlockEntity(pos) instanceof MantletBlockEntity mantlet) {
                mantlet.setColor(player, color);
                if (!player.isCreative()) stack.shrink(1);
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(),
                        SoundSource.BLOCKS, 0.6F, 1.1F);
                event.setUseBlock(TriState.FALSE);
                event.setUseItem(TriState.FALSE);
            }
        }
    }

    /** Maps common dyes to an RGB colour; returns -1 for non-dye items. */
    private static int dyeColor(ItemStack stack) {
        if (stack.getItem() instanceof net.minecraft.world.item.DyeItem dye) {
            return dye.getDyeColor().getTextureDiffuseColor();
        }
        return -1;
    }
}
