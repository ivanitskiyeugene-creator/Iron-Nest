package com.ironnest.addon.content.mantlet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/**
 * One exact fractional point on a Sable sub-level surface (or in the normal world when
 * {@code subLevelId} is empty). Coordinates are local to the sub-level pose, so moving or
 * reassembling the turret / gun carries the point with it.
 */
public record MantletPoint(
        Vec3 localPos,
        Vec3 normal,
        float bevelDegrees,
        java.util.UUID subLevelId) {

    public static final Codec<MantletPoint> CODEC = Codec.STRING.comapFlatMap(
            str -> {
                String[] parts = str.split(",");
                if (parts.length != 8) return com.mojang.serialization.DataResult.error(() -> "Invalid mantlet point");
                try {
                    return com.mojang.serialization.DataResult.success(new MantletPoint(
                            new Vec3(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2])),
                            new Vec3(Double.parseDouble(parts[3]), Double.parseDouble(parts[4]), Double.parseDouble(parts[5])),
                            Float.parseFloat(parts[6]),
                            java.util.UUID.fromString(parts[7])));
                } catch (Exception e) {
                    return com.mojang.serialization.DataResult.error(() -> "Invalid mantlet point: " + e.getMessage());
                }
            },
            p -> p.localPos.x() + "," + p.localPos.y() + "," + p.localPos.z() + ","
                    + p.normal.x() + "," + p.normal.y() + "," + p.normal.z() + ","
                    + p.bevelDegrees + "," + p.subLevelId);

    public static final StreamCodec<RegistryFriendlyByteBuf, MantletPoint> STREAM_CODEC =
            StreamCodec.of(MantletPoint::write, MantletPoint::read);

    public static final java.util.UUID WORLD_LEVEL = new java.util.UUID(0L, 0L);

    public MantletPoint {
        if (localPos == null || normal == null) throw new IllegalArgumentException("null mantlet point vectors");
        if (subLevelId == null) subLevelId = WORLD_LEVEL;
    }

    public boolean isWorld() {
        return WORLD_LEVEL.equals(subLevelId);
    }

    public static MantletPoint read(RegistryFriendlyByteBuf buf) {
        return new MantletPoint(
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readFloat(),
                buf.readUUID());
    }

    public static void write(RegistryFriendlyByteBuf buf, MantletPoint point) {
        buf.writeDouble(point.localPos.x());
        buf.writeDouble(point.localPos.y());
        buf.writeDouble(point.localPos.z());
        buf.writeDouble(point.normal.x());
        buf.writeDouble(point.normal.y());
        buf.writeDouble(point.normal.z());
        buf.writeFloat(point.bevelDegrees);
        buf.writeUUID(point.subLevelId);
    }

    public MantletPoint withBevel(float degrees) {
        return new MantletPoint(localPos, normal, degrees, subLevelId);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("X", localPos.x());
        tag.putDouble("Y", localPos.y());
        tag.putDouble("Z", localPos.z());
        tag.putDouble("NX", normal.x());
        tag.putDouble("NY", normal.y());
        tag.putDouble("NZ", normal.z());
        tag.putFloat("Bevel", bevelDegrees);
        tag.putUUID("SubLevel", subLevelId);
        return tag;
    }

    public static MantletPoint load(CompoundTag tag) {
        return new MantletPoint(
                new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")),
                new Vec3(tag.getDouble("NX"), tag.getDouble("NY"), tag.getDouble("NZ")),
                tag.getFloat("Bevel"),
                tag.contains("SubLevel") ? tag.getUUID("SubLevel") : WORLD_LEVEL);
    }
}
