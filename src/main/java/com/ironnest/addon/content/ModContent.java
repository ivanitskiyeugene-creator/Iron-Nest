package com.ironnest.addon.content;

import com.ironnest.addon.IronNested;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModContent {
    private ModContent() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(IronNested.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(IronNested.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, IronNested.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, IronNested.MOD_ID);

    public static final DeferredBlock<CableAnchorBlock> CABLE_ANCHOR =
            BLOCKS.register("cable_anchor", CableAnchorBlock::new);

    public static final DeferredItem<BlockItem> CABLE_ANCHOR_ITEM =
            ITEMS.registerSimpleBlockItem(CABLE_ANCHOR);

    /** Standalone decorative copy of Transmission &amp; Linkage's Giant Hydraulic Rod. */
    public static final DeferredItem<Item> GIANT_HYDRAULIC_ROD =
            ITEMS.register("giant_hydraulic_rod", () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CableAnchorBlockEntity>> CABLE_ANCHOR_BE =
            BLOCK_ENTITIES.register("cable_anchor", () ->
                    BlockEntityType.Builder.of(CableAnchorBlockEntity::new, CABLE_ANCHOR.get()).build(null));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CREATIVE_TAB =
            CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.ironnest_addon"))
                    .icon(() -> new ItemStack(CABLE_ANCHOR_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(CABLE_ANCHOR_ITEM.get());
                        output.accept(GIANT_HYDRAULIC_ROD.get());
                    })
                    .build());

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        CREATIVE_TABS.register(bus);
    }
}
