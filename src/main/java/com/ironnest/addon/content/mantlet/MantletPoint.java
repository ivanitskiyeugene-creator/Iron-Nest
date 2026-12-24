package com.ironnest.addon.content.mantlet;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/**
 * One exact fractional point on a Sable sub-level surface (or in the normal world when
 * {@code subLevelId} is empty). Coordinates are local to the sub-level pose, so moving or
 * reassembling the turret / gun carries the point with it.
 *
 * <p>{@code offset} is the player's custom shift along the face normal and {@code degrees}
 * is the custom flange / bevel angle in degrees (both editable per point).
 */
public record MantletPoint(
        Vec3 localPos,
        Vec3 normal,
        float offset,
        float degrees,
        java.util.UUID subLevelId) {

    public static final java.util.UUID WORLD_LEVEL = new java.util.UUID(0L, 0L);
    public static final float MAX_OFFSET = 0.75F;
    public static final float MAX_DEGREES = 180.0F;

    public static final StreamCodec<RegistryFriendlyByteBuf, MantletPoint> STREAM_CODEC =
            StreamCodec.of(MantletPoint::write, MantletPoint::read);

    public MantletPoint {
        if (localPos == null || normal == null) throw new IllegalArgumentException("null mantlet point vectors");
        if (subLevelId == null) subLevelId = WORLD_LEVEL;
        offset = Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, offset));
        degrees = Math.max(-MAX_DEGREES, Math.min(MAX_DEGREES, degrees));
    }

    /** Convenience constructor for a freshly clicked point with zero offset and angle. */
    public MantletPoint(Vec3 localPos, Vec3 normal, java.util.UUID subLevelId) {
        this(localPos, normal, 0.0F, 0.0F, subLevelId);
    }

    /** Backward-compatible constructor used by older persisted links. */
    public MantletPoint(Vec3 localPos, Vec3 normal, float bevelDegrees, java.util.UUID subLevelId) {
        this(localPos, normal, 0.0F, bevelDegrees, subLevelId);
    }

    public boolean isWorld() {
        return WORLD_LEVEL.equals(subLevelId);
    }

    /** Final position after applying the custom normal shift, in sub-level local space. */
    public Vec3 shiftedLocalPos() {
        return localPos.add(normal.scale(offset));
    }

    /** Final position in world space once the sub-level pose is known. */
    public Vec3 worldPos(Pose3dc pose) {
        Vec3 local = shiftedLocalPos();
        return pose == null ? local : pose.transformPosition(local);
    }

    public MantletPoint withOffset(float value) {
        return new MantletPoint(localPos, normal, value, degrees, subLevelId);
    }

    public MantletPoint withDegrees(float value) {
        return new MantletPoint(localPos, normal, offset, value, subLevelId);
    }

    public static MantletPoint read(RegistryFriendlyByteBuf buf) {
        return new MantletPoint(
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readFloat(),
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
        buf.writeFloat(point.offset);
        buf.writeFloat(point.degrees);
        buf.writeUUID(point.subLevelId);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("X", localPos.x());
        tag.putDouble("Y", localPos.y());
        tag.putDouble("Z", localPos.z());
        tag.putDouble("NX", normal.x());
        tag.putDouble("NY", normal.y());
        tag.putDouble("NZ", normal.z());
        tag.putFloat("Offset", offset);
        tag.putFloat("Degrees", degrees);
        tag.putUUID("SubLevel", subLevelId);
        return tag;
    }

    public static MantletPoint load(CompoundTag tag) {
        return new MantletPoint(
                new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")),
                new Vec3(tag.getDouble("NX"), tag.getDouble("NY"), tag.getDouble("NZ")),
                tag.contains("Offset") ? tag.getFloat("Offset") : 0.0F,
                tag.contains("Degrees") ? tag.getFloat("Degrees")
                        : (tag.contains("Bevel") ? tag.getFloat("Bevel") : 0.0F),
                tag.contains("SubLevel") ? tag.getUUID("SubLevel") : WORLD_LEVEL);
    }
}
