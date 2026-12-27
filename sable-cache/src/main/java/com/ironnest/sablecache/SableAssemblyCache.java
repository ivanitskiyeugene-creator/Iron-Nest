package com.ironnest.sablecache;

import com.ironnest.sablecache.cache.AnchorRegistry;
import com.ironnest.sablecache.cache.ServerCacheManager;
import com.ironnest.sablecache.content.CacheAnchorBlock;
import com.ironnest.sablecache.content.CacheAnchorBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Caches heavy Sable sub-level assembly computations behind a placeable anchor block. */
@Mod(SableAssemblyCache.MOD_ID)
public final class SableAssemblyCache {

    public static final String MOD_ID = "sable_cache";
    public static final Logger LOGGER = LogManager.getLogger("SableAssemblyCache");

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final DeferredBlock<CacheAnchorBlock> CACHE_ANCHOR =
            BLOCKS.register("cache_anchor", CacheAnchorBlock::new);
    public static final DeferredItem<BlockItem> CACHE_ANCHOR_ITEM =
            ITEMS.register("cache_anchor", () -> new BlockItem(CACHE_ANCHOR.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CacheAnchorBlockEntity>> CACHE_ANCHOR_BE =
            BLOCK_ENTITIES.register("cache_anchor", () ->
                    BlockEntityType.Builder.of(CacheAnchorBlockEntity::new, CACHE_ANCHOR.get()).build(null));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CREATIVE_TAB =
            CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.sable_cache"))
                    .icon(() -> new ItemStack(CACHE_ANCHOR_ITEM.get()))
                    .displayItems((params, output) -> output.accept(CACHE_ANCHOR_ITEM.get()))
                    .build());

    public SableAssemblyCache(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        CREATIVE_TABS.register(modBus);
        modBus.addListener(FMLCommonSetupEvent.class, event -> {
            LOGGER.info("[SableCache] Initialized; Sable assembly caching active");
        });

        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class,
                event -> ServerCacheManager.start(event.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> {
            ServerCacheManager.get(event.getServer()).clear();
            ServerCacheManager.stop();
            AnchorRegistry.clearAll();
        });
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
