package com.ironnest.addon.content;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.content.mantlet.MantletFrameBlock;
import com.ironnest.addon.content.mantlet.MantletFrameBlockEntity;
import com.ironnest.addon.content.mantlet.MantletRiveterItem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Deferred registration for all blocks, items, block entities and the creative tab.
 */
public final class ModContent {

    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(IronNested.MOD_ID);
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(IronNested.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, IronNested.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, IronNested.MOD_ID);

    public static final DeferredBlock<CableAnchorBlock> CABLE_ANCHOR =
            BLOCKS.register("cable_anchor", CableAnchorBlock::new);

    public static final DeferredItem<BlockItem> CABLE_ANCHOR_ITEM =
            ITEMS.registerSimpleBlockItem(CABLE_ANCHOR);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CableAnchorBlockEntity>> CABLE_ANCHOR_BE =
            BLOCK_ENTITIES.register("cable_anchor", () ->
                    BlockEntityType.Builder.of(CableAnchorBlockEntity::new, CABLE_ANCHOR.get()).build(null));

    public static final DeferredBlock<MantletFrameBlock> MANTLET_FRAME =
            BLOCKS.register("mantlet_frame", MantletFrameBlock::new);

    public static final DeferredItem<BlockItem> MANTLET_FRAME_ITEM =
            ITEMS.registerSimpleBlockItem(MANTLET_FRAME);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MantletFrameBlockEntity>> MANTLET_FRAME_BE =
            BLOCK_ENTITIES.register("mantlet_frame", () ->
                    BlockEntityType.Builder.of(MantletFrameBlockEntity::new, MANTLET_FRAME.get()).build(null));

    public static final DeferredItem<MantletRiveterItem> MANTLET_RIVETER =
            ITEMS.registerItem("mantlet_riveter", properties ->
                    new MantletRiveterItem(properties.stacksTo(1)));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CREATIVE_TAB =
            CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + IronNested.MOD_ID))
                    .icon(() -> new ItemStack(MANTLET_RIVETER.get()))
                    .displayItems((params, output) -> {
                        output.accept(CABLE_ANCHOR_ITEM.get());
                        output.accept(MANTLET_FRAME_ITEM.get());
                        output.accept(MANTLET_RIVETER.get());
                    })
                    .build());

    private ModContent() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        CREATIVE_TABS.register(modBus);
    }
}
