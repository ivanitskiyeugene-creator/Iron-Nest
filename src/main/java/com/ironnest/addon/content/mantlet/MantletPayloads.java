package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.client.MantletClientState;
import com.ironnest.addon.content.ModContent;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;

/** Network payloads for mantlet contour highlights, slack/paint updates and link sync. */
public final class MantletPayloads {

    public static final CustomPacketPayload.Type<SelectionSyncPayload> SELECTION_SYNC =
            new CustomPacketPayload.Type<>(IronNested.rl("mantlet_selection_sync"));
    public static final CustomPacketPayload.Type<UpdatePayload> UPDATE =
            new CustomPacketPayload.Type<>(IronNested.rl("mantlet_update"));
    public static final CustomPacketPayload.Type<RemovePayload> REMOVE =
            new CustomPacketPayload.Type<>(IronNested.rl("mantlet_remove"));
    public static final CustomPacketPayload.Type<SyncPayload> SYNC =
            new CustomPacketPayload.Type<>(IronNested.rl("mantlet_sync"));

    private MantletPayloads() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(SELECTION_SYNC, SelectionSyncPayload.CODEC, (p, c) ->
                c.enqueueWork(() -> MantletClientState.setSelection(p.selection)));
        registrar.playToServer(UPDATE, UpdatePayload.CODEC, (p, c) -> c.enqueueWork(() -> handleUpdate(p, c)));
        registrar.playToServer(REMOVE, RemovePayload.CODEC, (p, c) -> c.enqueueWork(() -> handleRemove(p, c)));
        registrar.playToClient(SYNC, SyncPayload.CODEC, (p, c) ->
                c.enqueueWork(() -> MantletClientState.apply(p.links)));
    }

    private static boolean hasRiveter(IPayloadContext context) {
        return context.player().getMainHandItem().is(ModContent.MANTLET_RIVETER.get())
                || context.player().getOffhandItem().is(ModContent.MANTLET_RIVETER.get());
    }

    private static void handleUpdate(UpdatePayload payload, IPayloadContext context) {
        if (!hasRiveter(context)) return;
        Level level = context.player().level();
        if (level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            MantletLink link = data.get(payload.id);
            if (link == null) return;
            if (payload.action == 0) link.setSlack(payload.value);
            else if (payload.action == 1) link.setColor((int) payload.value);
            else return;
            data.setDirty();
            PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    private static void handleRemove(RemovePayload payload, IPayloadContext context) {
        if (!hasRiveter(context)) return;
        Level level = context.player().level();
        if (level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            if (data.remove(payload.id)) PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    public static void syncSelection(net.minecraft.world.entity.player.Player player, MantletSelection selection) {
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, new SelectionSyncPayload(selection));
        }
    }

    public static void syncLevel(Level level) {
        if (level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    public record SelectionSyncPayload(MantletSelection selection) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<SelectionSyncPayload> type() { return SELECTION_SYNC; }
        public static final StreamCodec<RegistryFriendlyByteBuf, SelectionSyncPayload> CODEC =
                StreamCodec.of((buf, p) -> p.selection.write(buf),
                        buf -> new SelectionSyncPayload(MantletSelection.read(buf)));
    }

    public record UpdatePayload(java.util.UUID id, int action, float value) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<UpdatePayload> type() { return UPDATE; }
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdatePayload> CODEC =
                StreamCodec.of(UpdatePayload::write, UpdatePayload::read);

        public static void write(RegistryFriendlyByteBuf buf, UpdatePayload p) {
            buf.writeUUID(p.id);
            buf.writeByte(p.action);
            buf.writeFloat(p.value);
        }

        public static UpdatePayload read(RegistryFriendlyByteBuf buf) {
            return new UpdatePayload(buf.readUUID(), buf.readUnsignedByte(), buf.readFloat());
        }
    }

    public record RemovePayload(java.util.UUID id) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<RemovePayload> type() { return REMOVE; }
        public static final StreamCodec<RegistryFriendlyByteBuf, RemovePayload> CODEC =
                StreamCodec.of((buf, p) -> buf.writeUUID(p.id), buf -> new RemovePayload(buf.readUUID()));
    }

    public record SyncPayload(List<MantletLink> links) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<SyncPayload> type() { return SYNC; }
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncPayload> CODEC =
                StreamCodec.of(SyncPayload::write, SyncPayload::read);

        public static void write(RegistryFriendlyByteBuf buf, SyncPayload p) {
            buf.writeVarInt(p.links.size());
            for (MantletLink link : p.links) MantletLink.write(buf, link);
        }

        public static SyncPayload read(RegistryFriendlyByteBuf buf) {
            int count = buf.readVarInt();
            List<MantletLink> links = new ArrayList<>(Math.min(count, 128));
            for (int i = 0; i < count && i < 128; i++) links.add(MantletLink.read(buf));
            return new SyncPayload(links);
        }
    }
}
