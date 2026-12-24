package com.ironnest.addon.content.mantlet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/**
 * A mounted gun mantlet: six exact points on the turret embrasure contour paired with six
 * points on the gun barrel, plus paint, slack and manual bevel overrides.
 */
public class MantletLink {

    public static final int POINT_COUNT = 6;
    public static final float MIN_SLACK = 1.0F;
    public static final float MAX_SLACK = 2.5F;
    public static final int DEFAULT_COLOR = 0x2A2C2E;

    private final java.util.UUID id;
    private final List<MantletPoint> turretPoints = new ArrayList<>(POINT_COUNT);
    private final List<MantletPoint> barrelPoints = new ArrayList<>(POINT_COUNT);
    private float slack = 1.4F;
    private int color = DEFAULT_COLOR;

    public MantletLink(java.util.UUID id) {
        this.id = id;
    }

    public java.util.UUID getId() {
        return id;
    }

    public List<MantletPoint> turretPoints() {
        return turretPoints;
    }

    public List<MantletPoint> barrelPoints() {
        return barrelPoints;
    }

    public float slack() {
        return slack;
    }

    public void setSlack(float slack) {
        this.slack = Math.max(MIN_SLACK, Math.min(MAX_SLACK, slack));
    }

    public int color() {
        return color;
    }

    public void setColor(int color) {
        this.color = color;
    }

    public boolean isComplete() {
        return turretPoints.size() == POINT_COUNT && barrelPoints.size() == POINT_COUNT;
    }

    public void addTurretPoint(MantletPoint point) {
        if (turretPoints.size() < POINT_COUNT) turretPoints.add(point);
    }

    public void addBarrelPoint(MantletPoint point) {
        if (barrelPoints.size() < POINT_COUNT) barrelPoints.add(point);
    }

    public void adjustBevel(int index, float delta) {
        for (List<MantletPoint> list : List.of(turretPoints, barrelPoints)) {
            if (index >= 0 && index < list.size()) {
                MantletPoint p = list.get(index);
                float next = Math.max(-45.0F, Math.min(45.0F, Math.round((p.bevelDegrees() + delta) / 45.0F) * 45.0F));
                list.set(index, p.withBevel(next));
            }
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.put("TurretPoints", writePoints(turretPoints));
        tag.put("BarrelPoints", writePoints(barrelPoints));
        tag.putFloat("Slack", slack);
        tag.putInt("Color", color);
        return tag;
    }

    public static MantletLink load(CompoundTag tag) {
        MantletLink link = new MantletLink(tag.getUUID("Id"));
        readPoints(tag.getCompound("TurretPoints"), link.turretPoints);
        readPoints(tag.getCompound("BarrelPoints"), link.barrelPoints);
        link.setSlack(tag.contains("Slack") ? tag.getFloat("Slack") : 1.4F);
        link.setColor(tag.contains("Color") ? tag.getInt("Color") : DEFAULT_COLOR);
        return link;
    }

    private static CompoundTag writePoints(List<MantletPoint> points) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Count", points.size());
        for (int i = 0; i < points.size(); i++) {
            tag.put("P" + i, points.get(i).save());
        }
        return tag;
    }

    private static void readPoints(CompoundTag tag, List<MantletPoint> out) {
        int count = tag.getInt("Count");
        for (int i = 0; i < count && i < POINT_COUNT; i++) {
            if (tag.contains("P" + i)) out.add(MantletPoint.load(tag.getCompound("P" + i)));
        }
    }

    public static final Codec<MantletLink> CODEC = Codec.STRING.xmap(MantletLink::fromKey, MantletLink::toKey);

    public static MantletLink fromKey(String key) { return new MantletLink(java.util.UUID.fromString(key)); }
    public String toKey() { return id.toString(); }

    public static final StreamCodec<RegistryFriendlyByteBuf, MantletLink> STREAM_CODEC =
            StreamCodec.of(MantletLink::write, MantletLink::read);

    public static void write(RegistryFriendlyByteBuf buf, MantletLink link) {
        buf.writeUUID(link.id);
        buf.writeFloat(link.slack);
        buf.writeInt(link.color);
        buf.writeByte(link.turretPoints.size());
        for (MantletPoint p : link.turretPoints) MantletPoint.write(buf, p);
        buf.writeByte(link.barrelPoints.size());
        for (MantletPoint p : link.barrelPoints) MantletPoint.write(buf, p);
    }

    public static MantletLink read(RegistryFriendlyByteBuf buf) {
        MantletLink link = new MantletLink(buf.readUUID());
        link.setSlack(buf.readFloat());
        link.setColor(buf.readInt());
        int turretCount = buf.readUnsignedByte();
        for (int i = 0; i < turretCount && i < POINT_COUNT; i++) link.addTurretPoint(MantletPoint.read(buf));
        int barrelCount = buf.readUnsignedByte();
        for (int i = 0; i < barrelCount && i < POINT_COUNT; i++) link.addBarrelPoint(MantletPoint.read(buf));
        return link;
    }
}
