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

/**
 * Network payloads for mounting, adjusting, painting and removing gun mantlets.
 */
public final class MantletPayloads {

    public static final CustomPacketPayload.Type<AddPayload> ADD = new CustomPacketPayload.Type<>(IronNested.rl("mantlet_add"));
    public static final CustomPacketPayload.Type<UpdatePayload> UPDATE = new CustomPacketPayload.Type<>(IronNested.rl("mantlet_update"));
    public static final CustomPacketPayload.Type<RemovePayload> REMOVE = new CustomPacketPayload.Type<>(IronNested.rl("mantlet_remove"));
    public static final CustomPacketPayload.Type<SyncPayload> SYNC = new CustomPacketPayload.Type<>(IronNested.rl("mantlet_sync"));

    private MantletPayloads() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(ADD, AddPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> handleAdd(payload, context)));
        registrar.playToServer(UPDATE, UpdatePayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> handleUpdate(payload, context)));
        registrar.playToServer(REMOVE, RemovePayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> handleRemove(payload, context)));
        registrar.playToClient(SYNC, SyncPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> MantletClientState.apply(payload.links)));
    }

    private static boolean hasRiveter(IPayloadContext context) {
        return context.player().getMainHandItem().is(ModContent.MANTLET_RIVETER.get())
                || context.player().getOffhandItem().is(ModContent.MANTLET_RIVETER.get());
    }

    private static void handleAdd(AddPayload payload, IPayloadContext context) {
        if (!hasRiveter(context) || !payload.link.isComplete()) return;
        Level level = context.player().level();
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            data.put(payload.link);
            PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    private static void handleUpdate(UpdatePayload payload, IPayloadContext context) {
        if (!hasRiveter(context)) return;
        Level level = context.player().level();
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            MantletLink link = data.get(payload.id);
            if (link == null) return;
            switch (payload.action) {
                case 0 -> link.setSlack(payload.value);
                case 1 -> link.setColor((int) payload.value);
                case 2 -> link.adjustBevel(payload.index, payload.value);
                case 3 -> {
                    // Manual bevel adjustment on the player's in-progress selection point.
                    MantletSelection selection = MantletSelection.get(context.player());
                    MantletPoint[] points = selection.currentPoints();
                    if (payload.index >= 0 && payload.index < points.length && points[payload.index] != null) {
                        MantletPoint p = points[payload.index];
                        float next = Math.max(-45.0F, Math.min(45.0F, p.bevelDegrees() + payload.value));
                        points[payload.index] = p.withBevel(next);
                    }
                }
                default -> {
                    return;
                }
            }
            data.setDirty();
            PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    private static void handleRemove(RemovePayload payload, IPayloadContext context) {
        if (!hasRiveter(context)) return;
        Level level = context.player().level();
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            if (data.remove(payload.id)) {
                PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
            }
        }
    }

    public static void syncLevel(Level level) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    public record AddPayload(MantletLink link) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<AddPayload> type() { return ADD; }
        public static final CustomPacketPayload.Type<AddPayload> TYPE = ADD;
        public static final StreamCodec<RegistryFriendlyByteBuf, AddPayload> CODEC =
                MantletLink.STREAM_CODEC.map(AddPayload::new, AddPayload::link);
    }

    public record UpdatePayload(java.util.UUID id, int action, int index, float value) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<UpdatePayload> type() { return UPDATE; }
        public static final CustomPacketPayload.Type<UpdatePayload> TYPE = UPDATE;
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdatePayload> CODEC =
                StreamCodec.of(UpdatePayload::write, UpdatePayload::read);

        public static void write(RegistryFriendlyByteBuf buf, UpdatePayload p) {
            buf.writeUUID(p.id);
            buf.writeByte(p.action);
            buf.writeByte(p.index);
            buf.writeFloat(p.value);
        }

        public static UpdatePayload read(RegistryFriendlyByteBuf buf) {
            return new UpdatePayload(buf.readUUID(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readFloat());
        }
    }

    public record RemovePayload(java.util.UUID id) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<RemovePayload> type() { return REMOVE; }
        public static final CustomPacketPayload.Type<RemovePayload> TYPE = REMOVE;
        public static final StreamCodec<RegistryFriendlyByteBuf, RemovePayload> CODEC =
                StreamCodec.of((buf, p) -> buf.writeUUID(p.id), buf -> new RemovePayload(buf.readUUID()));
    }

    public record SyncPayload(List<MantletLink> links) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<SyncPayload> type() { return SYNC; }
        public static final CustomPacketPayload.Type<SyncPayload> TYPE = SYNC;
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
