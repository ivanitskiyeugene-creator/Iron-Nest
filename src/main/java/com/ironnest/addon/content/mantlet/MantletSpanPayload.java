package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.IronNested;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client -> server: Shift + wheel on a mantlet block adjusts its turret/barrel span. */
public record MantletSpanPayload(BlockPos pos, int delta) implements CustomPacketPayload {
    public static final Type<MantletSpanPayload> TYPE =
            new Type<>(IronNested.rl("mantlet_span"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MantletSpanPayload> CODEC =
            StreamCodec.of(MantletSpanPayload::write, MantletSpanPayload::read);

    private static void write(RegistryFriendlyByteBuf buf, MantletSpanPayload payload) {
        buf.writeBlockPos(payload.pos);
        buf.writeByte(payload.delta);
    }

    private static MantletSpanPayload read(RegistryFriendlyByteBuf buf) {
        return new MantletSpanPayload(buf.readBlockPos(), buf.readByte());
    }

    @Override
    public Type<MantletSpanPayload> type() {
        return TYPE;
    }

    public void handle(IPayloadContext context) {
        var player = context.player();
        var level = player.level();
        if (level.isClientSide) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof MantletBlockEntity mantlet) {
            mantlet.changeSpan(player, delta);
        }
    }
}
