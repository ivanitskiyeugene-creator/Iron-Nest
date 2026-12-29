package com.ironnest.sablecache.cache;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Pre-computed assembly data, stored relative to the Cache Anchor block.
 *
 * <p>Contains only lightweight, version-checked NBT: block offsets, mass properties,
 * packed voxel section data (with a serializable collider palette, because Rapier
 * collider handles are session-local and cannot be persisted verbatim). All positions
 * are relative to the anchor, so the anchor block alone identifies its cache in O(1)
 * without ever comparing block sets.
 */
public final class CachedSubLevelData {

    public static final int FORMAT_VERSION = 4;

    /** Describes how to recreate one Rapier voxel collider in the current session. */
    public record ColliderRecipe(double friction, double volume, double restitution,
                                 boolean liquid, String callbackKey, double[] boxes) {
        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putDouble("Friction", this.friction);
            tag.putDouble("Volume", this.volume);
            tag.putDouble("Restitution", this.restitution);
            tag.putBoolean("Liquid", this.liquid);
            if (this.callbackKey != null) tag.putString("Callback", this.callbackKey);
            tag.put("Boxes", writeDoubles(this.boxes));
            return tag;
        }

        public static ColliderRecipe fromNbt(CompoundTag tag) throws IOException {
            double[] boxes = readDoubles(tag, "Boxes");
            if (boxes.length % 6 != 0) throw new IOException("Invalid collider box array");
            return new ColliderRecipe(
                    tag.getDouble("Friction"), tag.getDouble("Volume"), tag.getDouble("Restitution"),
                    tag.getBoolean("Liquid"),
                    tag.contains("Callback", Tag.TAG_STRING) ? tag.getString("Callback") : null,
                    boxes);
        }
    }

    /** One 16x16x16 section, in xzy order, relative to the anchor's section. */
    public record CachedSection(int x, int y, int z, int[] packed) {
        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("X", this.x);
            tag.putInt("Y", this.y);
            tag.putInt("Z", this.z);
            tag.putIntArray("Packed", this.packed);
            return tag;
        }

        public static CachedSection fromNbt(CompoundTag tag) throws IOException {
            int[] packed = tag.getIntArray("Packed");
            if (packed.length != 4096) throw new IOException("Expected 4096 packed voxels, got " + packed.length);
            return new CachedSection(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"), packed);
        }
    }

    private final List<BlockPos> relativePositions;
    private final double mass;
    private final Vector3d centerOfMassOffset;
    private final Matrix3d inertiaTensor;
    private final List<ColliderRecipe> palette;
    private final List<CachedSection> sections;
    /** Normalized BlockState signatures, aligned with relativePositions. */
    private final List<String> stateSignatures;

    public CachedSubLevelData(List<BlockPos> relativePositions, double mass,
                              Vector3d centerOfMassOffset, Matrix3d inertiaTensor,
                              List<ColliderRecipe> palette, List<CachedSection> sections,
                              List<String> stateSignatures) {
        if (relativePositions.size() != stateSignatures.size()) {
            throw new IllegalArgumentException("Block positions and state signatures must have the same size");
        }
        this.relativePositions = List.copyOf(relativePositions);
        this.mass = mass;
        this.centerOfMassOffset = centerOfMassOffset;
        this.inertiaTensor = new Matrix3d(inertiaTensor);
        this.palette = List.copyOf(palette);
        this.sections = List.copyOf(sections);
        this.stateSignatures = List.copyOf(stateSignatures);
    }

    public List<BlockPos> relativePositions() { return this.relativePositions; }
    public List<String> stateSignatures() { return this.stateSignatures; }
    public double mass() { return this.mass; }
    public Vector3d centerOfMassOffset() { return this.centerOfMassOffset; }
    public Matrix3d inertiaTensor() { return this.inertiaTensor; }
    public List<ColliderRecipe> palette() { return this.palette; }
    public List<CachedSection> sections() { return this.sections; }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", FORMAT_VERSION);

        int[] coords = new int[this.relativePositions.size() * 3];
        for (int i = 0; i < this.relativePositions.size(); i++) {
            BlockPos p = this.relativePositions.get(i);
            coords[i * 3] = p.getX();
            coords[i * 3 + 1] = p.getY();
            coords[i * 3 + 2] = p.getZ();
        }
        tag.putIntArray("RelPositions", coords);

        ListTag signatures = new ListTag();
        for (String signature : this.stateSignatures) signatures.add(StringTag.valueOf(signature));
        tag.put("StateSignatures", signatures);

        tag.putDouble("Mass", this.mass);
        tag.put("ComOffset", writeDoubles(new double[]{
                this.centerOfMassOffset.x, this.centerOfMassOffset.y, this.centerOfMassOffset.z}));
        tag.put("Inertia", writeDoubles(new double[]{
                this.inertiaTensor.m00(), this.inertiaTensor.m01(), this.inertiaTensor.m02(),
                this.inertiaTensor.m10(), this.inertiaTensor.m11(), this.inertiaTensor.m12(),
                this.inertiaTensor.m20(), this.inertiaTensor.m21(), this.inertiaTensor.m22()}));

        ListTag paletteList = new ListTag();
        for (ColliderRecipe recipe : this.palette) paletteList.add(recipe.toNbt());
        tag.put("Palette", paletteList);

        ListTag sectionsList = new ListTag();
        for (CachedSection section : this.sections) sectionsList.add(section.toNbt());
        tag.put("Sections", sectionsList);
        return tag;
    }

    public static CachedSubLevelData fromNbt(CompoundTag tag) throws IOException {
        int version = tag.getInt("Version");
        if (version != FORMAT_VERSION) {
            throw new IOException("Unsupported cache version " + version + " (expected " + FORMAT_VERSION + ")");
        }
        int[] coords = tag.getIntArray("RelPositions");
        if (coords.length == 0 || coords.length % 3 != 0) {
            throw new IOException("Invalid or empty relative positions array");
        }
        List<BlockPos> positions = new ArrayList<>(coords.length / 3);
        for (int i = 0; i < coords.length; i += 3) {
            positions.add(new BlockPos(coords[i], coords[i + 1], coords[i + 2]));
        }

        double[] com = readDoubles(tag, "ComOffset");
        if (com.length != 3) throw new IOException("Invalid center of mass offset");
        double[] inertia = readDoubles(tag, "Inertia");
        if (inertia.length != 9) throw new IOException("Invalid inertia tensor");
        Matrix3d tensor = new Matrix3d(
                inertia[0], inertia[1], inertia[2],
                inertia[3], inertia[4], inertia[5],
                inertia[6], inertia[7], inertia[8]);

        List<ColliderRecipe> palette = new ArrayList<>();
        for (Tag t : tag.getList("Palette", Tag.TAG_COMPOUND)) {
            palette.add(ColliderRecipe.fromNbt((CompoundTag) t));
        }
        List<CachedSection> sections = new ArrayList<>();
        for (Tag t : tag.getList("Sections", Tag.TAG_COMPOUND)) {
            sections.add(CachedSection.fromNbt((CompoundTag) t));
        }
        if (sections.isEmpty()) throw new IOException("Cache contains no captured sections");

        List<String> signatures = new ArrayList<>(positions.size());
        ListTag signatureTags = tag.getList("StateSignatures", Tag.TAG_STRING);
        for (int i = 0; i < signatureTags.size(); i++) signatures.add(signatureTags.getString(i));
        if (signatures.size() != positions.size()) {
            throw new IOException("Block positions and state signatures do not match");
        }
        double mass = tag.getDouble("Mass");
        if (!Double.isFinite(mass) || mass <= 0.0) throw new IOException("Invalid cached mass");
        return new CachedSubLevelData(positions, mass,
                new Vector3d(com[0], com[1], com[2]), tensor, palette, sections, signatures);
    }

    private static ListTag writeDoubles(double[] values) {
        ListTag list = new ListTag();
        for (double v : values) list.add(DoubleTag.valueOf(v));
        return list;
    }

    private static double[] readDoubles(CompoundTag tag, String key) throws IOException {
        if (!tag.contains(key, Tag.TAG_LIST)) throw new IOException("Missing double list " + key);
        ListTag list = tag.getList(key, Tag.TAG_DOUBLE);
        double[] values = new double[list.size()];
        for (int i = 0; i < values.length; i++) values[i] = list.getDouble(i);
        return values;
    }
}
