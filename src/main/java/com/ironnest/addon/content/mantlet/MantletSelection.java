package com.ironnest.addon.content.mantlet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player Create-style ring selection for the mantlet riveter.
 *
 * <p>The player selects an arbitrary number of blocks forming the turret ring, can shift
 * individual points along their face normal and rotate their flange angle, confirms that
 * ring, then repeats for the barrel ring. All state is mirrored to the client via
 * {@link MantletPayloads.SelectionSyncPayload} so every selected block is highlighted.
 */
public class MantletSelection {

    public enum Stage {
        TURRET, BARREL, DONE
    }

    private static final Map<UUID, MantletSelection> SELECTIONS = new HashMap<>();

    private Stage stage = Stage.TURRET;
    private final List<MantletPoint> turret = new ArrayList<>();
    private final List<MantletPoint> barrel = new ArrayList<>();
    private int selectedIndex = 0;
    private float ringRadius = 1.5F;

    public static MantletSelection get(Player player) {
        return SELECTIONS.computeIfAbsent(player.getUUID(), id -> new MantletSelection());
    }

    public static MantletSelection get(UUID playerId) {
        return SELECTIONS.computeIfAbsent(playerId, id -> new MantletSelection());
    }

    public static void clear(Player player) { SELECTIONS.remove(player.getUUID()); }
    public static void clearAll() { SELECTIONS.clear(); }

    public Stage stage() { return stage; }
    public int selectedIndex() { return selectedIndex; }
    public float ringRadius() { return ringRadius; }
    public List<MantletPoint> turretPoints() { return turret; }
    public List<MantletPoint> barrelPoints() { return barrel; }

    public List<MantletPoint> currentPoints() {
        return stage == Stage.BARREL ? barrel : turret;
    }

    public boolean isEmpty() {
        return turret.isEmpty() && barrel.isEmpty() && stage == Stage.TURRET;
    }

    public boolean isComplete() {
        return stage == Stage.DONE
                && turret.size() >= MantletLink.MIN_POINTS
                && barrel.size() >= MantletLink.MIN_POINTS;
    }

    public void reset() {
        stage = Stage.TURRET;
        turret.clear();
        barrel.clear();
        selectedIndex = 0;
        ringRadius = 1.5F;
    }

    /** Snaps a face normal to 0 or +/-45 degrees for bevel surfaces. */
    public static float bevelFromNormal(Vec3 normal) {
        double horizontal = Math.hypot(normal.x(), normal.z());
        double vertical = Math.abs(normal.y());
        if (horizontal > 1.0E-3 && vertical > 1.0E-3 && Math.abs(horizontal - vertical) < 0.35) {
            return 45.0F;
        }
        return 0.0F;
    }

    public boolean addPoint(UUID subLevelId, Vec3 localPos, Vec3 localNormal) {
        if (stage == Stage.DONE) return false;
        Vec3 normal = localNormal.lengthSqr() < 1.0E-8 ? new Vec3(0, 1, 0) : localNormal.normalize();
        List<MantletPoint> points = currentPoints();
        points.add(new MantletPoint(localPos, normal, 0.0F, bevelFromNormal(normal), subLevelId));
        selectedIndex = points.size() - 1;
        return isComplete();
    }

    /**
     * One-click Create-style ring: generates a regular ring of points lying in the clicked
     * block face's plane around the clicked location, in sub-level local coordinates.
     */
    public void addAutoRing(UUID subLevelId, Vec3 localPos, Vec3 localNormal, int count) {
        if (stage == Stage.DONE) return;
        Vec3 n = localNormal.lengthSqr() < 1.0E-8 ? new Vec3(0, 1, 0) : localNormal.normalize();
        Vec3 u = Math.abs(n.y) < 0.9 ? n.cross(new Vec3(0, 1, 0)).normalize()
                : n.cross(new Vec3(1, 0, 0)).normalize();
        Vec3 v = n.cross(u).normalize();
        int segments = Math.max(4, Math.min(64, count));
        List<MantletPoint> points = currentPoints();
        points.clear();
        for (int i = 0; i < segments; i++) {
            double angle = 2.0 * Math.PI * i / segments;
            Vec3 pos = localPos.add(u.scale(Math.cos(angle) * ringRadius))
                    .add(v.scale(Math.sin(angle) * ringRadius));
            points.add(new MantletPoint(pos, n, 0.0F, 0.0F, subLevelId));
        }
        selectedIndex = 0;
    }

    public void setRingRadius(float radius) {
        ringRadius = Math.max(0.5F, Math.min(6.0F, Math.round(radius * 4.0F) / 4.0F));
    }

    public void removeLast() {
        if (stage == Stage.DONE) return;
        List<MantletPoint> points = currentPoints();
        if (!points.isEmpty()) points.remove(points.size() - 1);
        selectedIndex = Math.max(0, Math.min(selectedIndex, points.size() - 1));
    }

    public void selectIndex(int index) {
        List<MantletPoint> points = currentPoints();
        if (points.isEmpty()) { selectedIndex = 0; return; }
        selectedIndex = Math.floorMod(index, points.size());
    }

    public void adjustSelected(float offsetDelta, float degreesDelta) {
        List<MantletPoint> points = currentPoints();
        if (selectedIndex < 0 || selectedIndex >= points.size()) return;
        MantletPoint p = points.get(selectedIndex);
        float offset = Math.max(-MantletPoint.MAX_OFFSET,
                Math.min(MantletPoint.MAX_OFFSET, Math.round((p.offset() + offsetDelta) * 20.0F) / 20.0F));
        float degrees = Math.max(-MantletPoint.MAX_DEGREES,
                Math.min(MantletPoint.MAX_DEGREES, p.degrees() + degreesDelta));
        points.set(selectedIndex, new MantletPoint(p.localPos(), p.normal(), offset, degrees, p.subLevelId()));
    }

    /** Confirms the current ring, advancing to the barrel ring and then finalising. */
    public boolean confirmRing() {
        if (stage == Stage.TURRET && turret.size() >= MantletLink.MIN_POINTS) {
            stage = Stage.BARREL;
            selectedIndex = 0;
            return false;
        }
        if (stage == Stage.BARREL && barrel.size() >= MantletLink.MIN_POINTS) {
            stage = Stage.DONE;
            return true;
        }
        return false;
    }

    public MantletLink buildLink() {
        if (!isComplete()) return null;
        MantletLink link = new MantletLink(UUID.randomUUID());
        link.turretPoints().addAll(turret);
        link.barrelPoints().addAll(barrel);
        return link;
    }

    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeByte(stage.ordinal());
        buf.writeVarInt(selectedIndex);
        buf.writeFloat(ringRadius);
        writePoints(buf, turret);
        writePoints(buf, barrel);
    }

    public static MantletSelection read(RegistryFriendlyByteBuf buf) {
        MantletSelection s = new MantletSelection();
        s.stage = Stage.values()[Math.min(Stage.values().length - 1, buf.readUnsignedByte())];
        s.selectedIndex = buf.readVarInt();
        s.ringRadius = buf.readFloat();
        readPoints(buf, s.turret);
        readPoints(buf, s.barrel);
        return s;
    }

    private static void writePoints(RegistryFriendlyByteBuf buf, List<MantletPoint> points) {
        buf.writeVarInt(points.size());
        for (MantletPoint p : points) MantletPoint.write(buf, p);
    }

    private static void readPoints(RegistryFriendlyByteBuf buf, List<MantletPoint> out) {
        int count = Math.min(buf.readVarInt(), 256);
        for (int i = 0; i < count; i++) out.add(MantletPoint.read(buf));
    }
}
