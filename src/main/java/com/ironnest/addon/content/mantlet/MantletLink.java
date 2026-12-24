package com.ironnest.addon.content.mantlet;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A mounted gun mantlet: an arbitrary-length ring of points on the turret embrasure paired
 * with a ring of points on the gun barrel, plus paint, slack and per-point customisation.
 *
 * <p>There is no fixed 6-point cap: each ring may contain as many selected blocks as needed
 * (at least two points per ring).
 */
public class MantletLink {

    public static final int MIN_POINTS = 2;
    public static final float MIN_SLACK = 0.9F;
    public static final float MAX_SLACK = 2.5F;
    public static final int DEFAULT_COLOR = 0x2A2C2E;

    private final UUID id;
    private final List<MantletPoint> turretPoints = new ArrayList<>();
    private final List<MantletPoint> barrelPoints = new ArrayList<>();
    private float slack = 1.15F;
    private int color = DEFAULT_COLOR;

    public MantletLink(UUID id) {
        this.id = id;
    }

    public UUID getId() { return id; }
    public List<MantletPoint> turretPoints() { return turretPoints; }
    public List<MantletPoint> barrelPoints() { return barrelPoints; }
    public float slack() { return slack; }
    public int color() { return color; }

    public void setSlack(float slack) {
        this.slack = Math.max(MIN_SLACK, Math.min(MAX_SLACK, slack));
    }

    public void setColor(int color) { this.color = color; }

    public boolean isComplete() {
        return turretPoints.size() >= MIN_POINTS && barrelPoints.size() >= MIN_POINTS;
    }

    public void addTurretPoint(MantletPoint point) { turretPoints.add(point); }
    public void addBarrelPoint(MantletPoint point) { barrelPoints.add(point); }

    /** Applies a custom offset or angle delta to one point of either ring. */
    public void adjustPoint(boolean turret, int index, float offsetDelta, float degreesDelta) {
        List<MantletPoint> list = turret ? turretPoints : barrelPoints;
        if (index < 0 || index >= list.size()) return;
        MantletPoint p = list.get(index);
        float offset = Math.max(-MantletPoint.MAX_OFFSET,
                Math.min(MantletPoint.MAX_OFFSET, Math.round((p.offset() + offsetDelta) * 20.0F) / 20.0F));
        float degrees = Math.max(-MantletPoint.MAX_DEGREES,
                Math.min(MantletPoint.MAX_DEGREES, p.degrees() + degreesDelta));
        list.set(index, new MantletPoint(p.localPos(), p.normal(), offset, degrees, p.subLevelId()));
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
        link.setSlack(tag.contains("Slack") ? tag.getFloat("Slack") : 1.15F);
        link.setColor(tag.contains("Color") ? tag.getInt("Color") : DEFAULT_COLOR);
        return link;
    }

    private static CompoundTag writePoints(List<MantletPoint> points) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Count", points.size());
        for (int i = 0; i < points.size(); i++) tag.put("P" + i, points.get(i).save());
        return tag;
    }

    private static void readPoints(CompoundTag tag, List<MantletPoint> out) {
        int count = tag.getInt("Count");
        for (int i = 0; i < count; i++) {
            if (tag.contains("P" + i)) out.add(MantletPoint.load(tag.getCompound("P" + i)));
        }
    }

    public static final Codec<MantletLink> CODEC = Codec.STRING.xmap(MantletLink::fromKey, MantletLink::toKey);

    public static MantletLink fromKey(String key) { return new MantletLink(UUID.fromString(key)); }
    public String toKey() { return id.toString(); }

    public static final StreamCodec<RegistryFriendlyByteBuf, MantletLink> STREAM_CODEC =
            StreamCodec.of(MantletLink::write, MantletLink::read);

    public static void write(RegistryFriendlyByteBuf buf, MantletLink link) {
        buf.writeUUID(link.id);
        buf.writeFloat(link.slack);
        buf.writeInt(link.color);
        buf.writeVarInt(link.turretPoints.size());
        for (MantletPoint p : link.turretPoints) MantletPoint.write(buf, p);
        buf.writeVarInt(link.barrelPoints.size());
        for (MantletPoint p : link.barrelPoints) MantletPoint.write(buf, p);
    }

    public static MantletLink read(RegistryFriendlyByteBuf buf) {
        MantletLink link = new MantletLink(buf.readUUID());
        link.setSlack(buf.readFloat());
        link.setColor(buf.readInt());
        int turretCount = Math.min(buf.readVarInt(), 256);
        for (int i = 0; i < turretCount; i++) link.addTurretPoint(MantletPoint.read(buf));
        int barrelCount = Math.min(buf.readVarInt(), 256);
        for (int i = 0; i < barrelCount; i++) link.addBarrelPoint(MantletPoint.read(buf));
        return link;
    }
}
