package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.IronNested;
import com.ironnest.addon.client.MantletClientState;
import com.ironnest.addon.content.ModContent;
import net.minecraft.ChatFormatting;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;

/**
 * Network payloads for Create-style ring selection, mounting, adjusting and removing mantlets.
 */
public final class MantletPayloads {

    public static final CustomPacketPayload.Type<ActionPayload> ACTION =
            new CustomPacketPayload.Type<>(IronNested.rl("mantlet_action"));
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
        registrar.playToServer(ACTION, ActionPayload.CODEC, (p, c) -> c.enqueueWork(() -> handleAction(p, c)));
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

    private static void handleAction(ActionPayload payload, IPayloadContext context) {
        if (!hasRiveter(context)) return;
        Level level = context.player().level();
        if (level.isClientSide) return;
        var player = context.player();
        MantletSelection selection = MantletSelection.get(player);

        switch (payload.action) {
            case 0 -> { // add one selected block face point
                if (validPoint(level, payload.subLevelId)) {
                    selection.addPoint(payload.subLevelId, payload.pos, payload.normal);
                }
            }
            case 1 -> { // one-click auto ring in the clicked face plane
                if (validPoint(level, payload.subLevelId)) {
                    selection.addAutoRing(payload.subLevelId, payload.pos, payload.normal, payload.index);
                }
            }
            case 2 -> selection.removeLast();
            case 3 -> selection.reset();
            case 4 -> { // confirm current ring / rivet finished mantlet
                boolean finished = selection.confirmRing();
                if (finished) {
                    MantletLink link = selection.buildLink();
                    selection.reset();
                    if (link != null && level instanceof ServerLevel serverLevel) {
                        serverLevel.getDataStorage()
                                .computeIfAbsent(MantletData.factory(), MantletData.NAME).put(link);
                        syncLevel(level);
                        player.displayClientMessage(
                                Component.translatable("chat.ironnest_addon.mantlet.complete")
                                        .withStyle(ChatFormatting.GREEN), false);
                    }
                } else if (selection.stage() == MantletSelection.Stage.BARREL) {
                    player.displayClientMessage(
                            Component.translatable("chat.ironnest_addon.mantlet.barrel_ring",
                                    selection.turretPoints().size()).withStyle(ChatFormatting.GOLD), false);
                }
            }
            case 5 -> selection.selectIndex(payload.index);
            case 6 -> selection.adjustSelected(payload.valueA, payload.valueB);
            case 7 -> selection.setRingRadius(payload.valueA);
            default -> { return; }
        }
        PacketDistributor.sendToPlayer((net.minecraft.server.level.ServerPlayer) player,
                new SelectionSyncPayload(selection));
    }

    private static boolean validPoint(Level level, java.util.UUID subLevelId) {
        if (subLevelId == null) return false;
        if (MantletPoint.WORLD_LEVEL.equals(subLevelId)) return true;
        return MantletGeometry.poseFor(level, subLevelId, 1.0F) != null;
    }

    private static void handleUpdate(UpdatePayload payload, IPayloadContext context) {
        if (!hasRiveter(context)) return;
        Level level = context.player().level();
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            MantletLink link = data.get(payload.id);
            if (link == null) return;
            switch (payload.action) {
                case 0 -> link.setSlack(payload.valueA);
                case 1 -> link.setColor((int) payload.valueA);
                case 2 -> link.adjustPoint(payload.turret, payload.index, payload.valueA, payload.valueB);
                default -> { return; }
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
            if (data.remove(payload.id)) PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    public static void syncLevel(Level level) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            MantletData data = serverLevel.getDataStorage().computeIfAbsent(MantletData.factory(), MantletData.NAME);
            PacketDistributor.sendToAllPlayers(new SyncPayload(data.copyLinks()));
        }
    }

    public record ActionPayload(int action, Vec3 pos, Vec3 normal, java.util.UUID subLevelId,
                                int index, float valueA, float valueB) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<ActionPayload> type() { return ACTION; }
        public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> CODEC =
                StreamCodec.of(ActionPayload::write, ActionPayload::read);

        public static void write(RegistryFriendlyByteBuf buf, ActionPayload p) {
            buf.writeVarInt(p.action);
            buf.writeDouble(p.pos.x()); buf.writeDouble(p.pos.y()); buf.writeDouble(p.pos.z());
            buf.writeDouble(p.normal.x()); buf.writeDouble(p.normal.y()); buf.writeDouble(p.normal.z());
            buf.writeUUID(p.subLevelId);
            buf.writeVarInt(p.index);
            buf.writeFloat(p.valueA);
            buf.writeFloat(p.valueB);
        }

        public static ActionPayload read(RegistryFriendlyByteBuf buf) {
            return new ActionPayload(buf.readVarInt(),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readUUID(), buf.readVarInt(), buf.readFloat(), buf.readFloat());
        }

        public static ActionPayload simple(int action) {
            return new ActionPayload(action, Vec3.ZERO, new Vec3(0, 1, 0),
                    MantletPoint.WORLD_LEVEL, 0, 0.0F, 0.0F);
        }
    }

    public record SelectionSyncPayload(MantletSelection selection) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<SelectionSyncPayload> type() { return SELECTION_SYNC; }
        public static final StreamCodec<RegistryFriendlyByteBuf, SelectionSyncPayload> CODEC =
                StreamCodec.of((buf, p) -> p.selection.write(buf),
                        buf -> new SelectionSyncPayload(MantletSelection.read(buf)));
    }

    public record UpdatePayload(java.util.UUID id, int action, boolean turret, int index,
                                float valueA, float valueB) implements CustomPacketPayload {
        @Override public CustomPacketPayload.Type<UpdatePayload> type() { return UPDATE; }
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdatePayload> CODEC =
                StreamCodec.of(UpdatePayload::write, UpdatePayload::read);

        public static void write(RegistryFriendlyByteBuf buf, UpdatePayload p) {
            buf.writeUUID(p.id);
            buf.writeByte(p.action);
            buf.writeBoolean(p.turret);
            buf.writeVarInt(p.index);
            buf.writeFloat(p.valueA);
            buf.writeFloat(p.valueB);
        }

        public static UpdatePayload read(RegistryFriendlyByteBuf buf) {
            return new UpdatePayload(buf.readUUID(), buf.readUnsignedByte(), buf.readBoolean(),
                    buf.readVarInt(), buf.readFloat(), buf.readFloat());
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
