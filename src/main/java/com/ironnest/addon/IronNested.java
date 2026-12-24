package com.ironnest.addon;

import com.ironnest.addon.client.CableRenderer;
import com.ironnest.addon.client.MantletClientState;
import com.ironnest.addon.client.MantletRenderer;
import com.ironnest.addon.content.CableAnchorRegistry;
import com.ironnest.addon.content.ModContent;
import com.ironnest.addon.content.mantlet.MantletContour;
import com.ironnest.addon.content.mantlet.MantletData;
import com.ironnest.addon.content.mantlet.MantletLink;
import com.ironnest.addon.content.mantlet.MantletPayloads;
import com.ironnest.addon.content.mantlet.MantletRiveterItem;
import com.ironnest.addon.content.mantlet.MantletSelection;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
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
        NeoForge.EVENT_BUS.addListener(MantletClientState::onClientTick);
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

    /** Server-side 2-click mantlet riveting and Copycat-style frame configuration. */
    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        var player = event.getEntity();
        BlockPos pos = event.getPos();
        ItemStack stack = event.getItemStack();
        BlockEntity be = level.getBlockEntity(pos);
        Level blockLevel = be != null && be.getLevel() != null ? be.getLevel() : level;
        boolean isFrame = level.getBlockState(pos).is(ModContent.MANTLET_FRAME.get())
                || blockLevel.getBlockState(pos).is(ModContent.MANTLET_FRAME.get());

        // Dye / sponge / water: paint or wash the nearest mounted mantlet.
        int color = stack.is(Items.SPONGE) || stack.is(Items.WATER_BUCKET) || stack.is(Items.MILK_BUCKET)
                ? MantletLink.DEFAULT_COLOR : MantletRiveterItem.dyeColor(stack);
        if (color >= 0) {
            InteractionResult result = MantletRiveterItem.paintAt(level, event.getHitVec().getLocation(), color);
            if (result.consumesAction()) {
                event.setUseBlock(TriState.FALSE);
                event.setUseItem(TriState.FALSE);
            }
            return;
        }

        // Mantlet riveter: sneak removes, otherwise 2-click contour riveting.
        if (stack.is(ModContent.MANTLET_RIVETER.get())) {
            if (player.isShiftKeyDown()) {
                MantletRiveterItem.removeAt(level, event.getHitVec().getLocation());
                event.setUseBlock(TriState.FALSE);
                event.setUseItem(TriState.FALSE);
                return;
            }
            if (!isFrame) {
                actionBar(player, "chat.ironnest_addon.mantlet.need_frame", ChatFormatting.GOLD);
                event.setUseBlock(TriState.FALSE);
                event.setUseItem(TriState.FALSE);
                return;
            }
            MantletContour.Result clicked = MantletContour.collect(blockLevel, level, pos);
            if (clicked == null) {
                actionBar(player, "chat.ironnest_addon.mantlet.no_contour", ChatFormatting.RED);
                event.setUseBlock(TriState.FALSE);
                event.setUseItem(TriState.FALSE);
                return;
            }
            MantletSelection selection = MantletSelection.get(player);
            if (selection.isEmpty()) {
                selection.setTurret(clicked.blocks(), clicked.subLevelId());
                MantletPayloads.syncSelection(player, selection);
                actionBar(player, "chat.ironnest_addon.mantlet.first_ring",
                        ChatFormatting.AQUA, clicked.blocks().size());
            } else {
                BlockPos firstPos = selection.turretBlocks().get(0);
                boolean sameRing = clicked.blocks().contains(pos)
                        && java.util.Objects.equals(clicked.subLevelId(), selection.turretSubLevelId());
                if (sameRing && clicked.blocks().size() == selection.turretBlocks().size()) {
                    selection.reset();
                    MantletPayloads.syncSelection(player, selection);
                    actionBar(player, "chat.ironnest_addon.selection_cancelled", ChatFormatting.GRAY);
                } else {
                    BlockEntity firstBe = level.getBlockEntity(firstPos);
                    MantletContour.Result first = MantletContour.collect(
                            firstBe != null && firstBe.getLevel() != null ? firstBe.getLevel() : level,
                            level, firstPos);
                    selection.reset();
                    MantletPayloads.syncSelection(player, selection);
                    if (first != null && level instanceof ServerLevel serverLevel) {
                        MantletLink link = MantletContour.buildLink(level, first, clicked);
                        serverLevel.getDataStorage()
                                .computeIfAbsent(MantletData.factory(), MantletData.NAME).put(link);
                        MantletPayloads.syncLevel(level);
                        level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(),
                                SoundSource.BLOCKS, 0.7F, 1.0F);
                        actionBar(player, "chat.ironnest_addon.mantlet.complete", ChatFormatting.GREEN);
                    } else {
                        actionBar(player, "chat.ironnest_addon.mantlet.no_contour", ChatFormatting.RED);
                    }
                }
            }
            event.setUseBlock(TriState.FALSE);
            event.setUseItem(TriState.FALSE);
            return;
        }

        // Copycat-style insertion of any block's texture into a Mantlet Frame.
        if (isFrame && be instanceof com.ironnest.addon.content.mantlet.MantletFrameBlockEntity frameBe) {
            if (player.isShiftKeyDown() && stack.isEmpty()) {
                frameBe.clearCopiedState();
                actionBar(player, "chat.ironnest_addon.mantlet.frame_cleared", ChatFormatting.GRAY);
                event.setUseBlock(TriState.FALSE);
                return;
            }
            if (stack.getItem() instanceof BlockItem blockItem) {
                    if (frameBe.setCopiedState(blockItem.getBlock().defaultBlockState())) {
                    if (!player.isCreative()) stack.shrink(1);
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, 1.2F);
                    actionBar(player, "chat.ironnest_addon.mantlet.frame_inserted", ChatFormatting.GOLD);
                    event.setUseBlock(TriState.FALSE);
                    event.setUseItem(TriState.FALSE);
                }
            }
        }
    }

    private static void actionBar(net.minecraft.world.entity.player.Player player, String key,
                                  ChatFormatting color, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(color), true);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 100 == 0) MantletPayloads.syncLevel(server.overworld());
    }
}
