package com.ironnest.addon.content;

import dev.letitwalk.content.CordLinks;
import dev.letitwalk.content.ConnectorBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Purely decorative cable anchor powered by Let It Walk's cord system.
 *
 * <p>Cord physics, ribbon rendering, slack, dye and Sable sub-level poses are all handled by
 * {@code dev.letitwalk.client.CordRenderer} and {@code CordLinks}; this block entity only
 * stores the decorative cord UUIDs and offers a two-click link/cut interaction. No power,
 * walker control or other gameplay logic.
 */
public class CableAnchorBlockEntity extends ConnectorBlockEntity {
    private static final int PORT = 0;
    private static final Map<UUID, BlockPos> PENDING = new HashMap<>();

    public CableAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.CABLE_ANCHOR_BE.get(), pos, state);
    }

    public InteractionResult onRightClick(Player player) {
        if (level == null || level.isClientSide) return InteractionResult.SUCCESS;
        UUID playerId = player.getUUID();
        BlockPos pendingPos = PENDING.remove(playerId);

        if (pendingPos == null) {
            if (CordLinks.linked(this, PORT)) {
                CordLinks.cut(this, PORT);
                sync();
                message(player, "chat.ironnest_addon.cable_cut");
                feedback();
                return InteractionResult.SUCCESS;
            }
            PENDING.put(playerId, worldPosition);
            message(player, "chat.ironnest_addon.first_anchor");
            feedback();
            return InteractionResult.SUCCESS;
        }

        if (pendingPos.equals(worldPosition)) {
            message(player, "chat.ironnest_addon.selection_cancelled");
            feedback();
            return InteractionResult.SUCCESS;
        }

        if (level.getBlockEntity(pendingPos) instanceof CableAnchorBlockEntity first) {
            CordLinks.connect(first, PORT, this, PORT);
            first.sync();
            sync();
            message(player, "chat.ironnest_addon.cable_linked");
        } else {
            message(player, "chat.ironnest_addon.must_share_sublevel");
        }
        feedback();
        return InteractionResult.SUCCESS;
    }

    private void sync() {
        setChanged();
        syncToClients();
    }

    private static void message(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(ChatFormatting.GRAY), true);
    }

    private void feedback() {
        if (level != null) {
            level.playSound(null, worldPosition, SoundEvents.UI_BUTTON_CLICK.value(),
                    SoundSource.BLOCKS, 0.6F, 1.1F);
        }
    }
}
