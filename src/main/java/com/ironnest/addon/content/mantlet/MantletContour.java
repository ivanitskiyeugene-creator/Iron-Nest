package com.ironnest.addon.content.mantlet;

import com.ironnest.addon.content.CableAnchorRegistry;
import com.ironnest.addon.content.ModContent;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Builds a smooth, non-twisting mantlet from two connected loops of Mantlet Frame blocks.
 *
 * <p>A 6-connected BFS collects the frame blocks of one loop inside their Sable sub-level.
 * The outer perimeter of the 2D footprint is traced as an ordered closed polygon; both
 * contours are then sorted in the same angular direction around the turret-to-barrel axis,
 * start-aligned by minimum distance and uniformly resampled to {@link #SEGMENTS} points.
 */
public final class MantletContour {

    public static final int SEGMENTS = 20;
    public static final int MAX_BLOCKS = 512;

    private MantletContour() {}

    public record Result(List<BlockPos> blocks, UUID subLevelId, List<Vec3> worldPoints, Vec3 centroid) {}

    /** Collect the connected frame component at {@code origin} and trace its outer perimeter. */
    public static Result collect(Level blockLevel, Level mainLevel, BlockPos origin) {
        if (!blockLevel.getBlockState(origin).is(ModContent.MANTLET_FRAME.get())) return null;
        UUID subLevelId = CableAnchorRegistry.subLevelIdAt(blockLevel, origin);
        Set<BlockPos> visited = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        visited.add(origin);
        queue.add(origin);
        int[] dx = {1, -1, 0, 0, 0, 0};
        int[] dy = {0, 0, 1, -1, 0, 0};
        int[] dz = {0, 0, 0, 0, 1, -1};

        while (!queue.isEmpty() && visited.size() <= MAX_BLOCKS) {
            BlockPos p = queue.poll();
            for (int d = 0; d < 6; d++) {
                BlockPos n = p.offset(dx[d], dy[d], dz[d]);
                if (visited.contains(n)) continue;
                if (!blockLevel.getBlockState(n).is(ModContent.MANTLET_FRAME.get())) continue;
                if (!Objects.equals(subLevelId, CableAnchorRegistry.subLevelIdAt(blockLevel, n))) continue;
                visited.add(n);
                queue.add(n);
            }
        }
        if (visited.size() < 4) return null;

        List<BlockPos> blocks = new ArrayList<>(visited);
        List<Vec3> ordered = orderedPerimeter(blocks);
        if (ordered.size() < 4) return null;
        Pose3dc pose = subLevelId == null || MantletPoint.WORLD_LEVEL.equals(subLevelId)
                ? null : MantletGeometry.poseFor(mainLevel, subLevelId, 1.0F);
        if (subLevelId != null && pose == null) return null;
        if (pose != null) {
            List<Vec3> world = new ArrayList<>(ordered.size());
            for (Vec3 local : ordered) world.add(pose.transformPosition(local));
            ordered = world;
        }
        return new Result(blocks, subLevelId, ordered, centroid(ordered));
    }

    /** Determine the dominant loop plane and trace its outer boundary in absolute block coordinates. */
    private static List<Vec3> orderedPerimeter(List<BlockPos> blocks) {
        double[] min = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] max = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (BlockPos p : blocks) {
            double[] c = {p.getX(), p.getY(), p.getZ()};
            for (int a = 0; a < 3; a++) {
                min[a] = Math.min(min[a], c[a]);
                max[a] = Math.max(max[a], c[a]);
            }
        }
        int normalAxis = 0;
        double smallest = max[0] - min[0];
        for (int a = 1; a < 3; a++) {
            double span = max[a] - min[a];
            if (span < smallest) { smallest = span; normalAxis = a; }
        }
        int uAxis = (normalAxis + 1) % 3;
        int vAxis = (normalAxis + 2) % 3;
        double normalCenter = Math.floor((min[normalAxis] + max[normalAxis]) * 0.5) + 0.5;

        Set<Long> cells = new HashSet<>();
        for (BlockPos p : blocks) cells.add(key(coord(p, uAxis), coord(p, vAxis)));

        // Directed boundary edges around each occupied cell (counter-clockwise).
        Map<Long, List<Long>> next = new HashMap<>();
        for (long k : cells) {
            int u = uOf(k), v = vOf(k);
            if (!cells.contains(key(u + 1, v))) addEdge(next, key(u + 1, v), key(u + 1, v + 1));
            if (!cells.contains(key(u, v + 1))) addEdge(next, key(u + 1, v + 1), key(u, v + 1));
            if (!cells.contains(key(u - 1, v))) addEdge(next, key(u, v + 1), key(u, v));
            if (!cells.contains(key(u, v - 1))) addEdge(next, key(u, v), key(u + 1, v));
        }

        List<Long> best = null;
        double bestArea = -1.0;
        Set<Long> seenEdges = new HashSet<>();
        for (long start : new HashSet<>(next.keySet())) {
            for (long firstNext : next.get(start)) {
                long firstKey = edgeKey(start, firstNext);
                if (seenEdges.contains(firstKey)) continue;
                List<Long> loop = new ArrayList<>();
                long cur = start, nxt = firstNext;
                int guard = 0;
                while (guard++ < 4096) {
                    loop.add(cur);
                    long ek = edgeKey(cur, nxt);
                    if (seenEdges.contains(ek)) break;
                    seenEdges.add(ek);
                    List<Long> options = next.get(nxt);
                    if (options == null || options.isEmpty()) break;
                    final long from = nxt;
                    cur = nxt;
                    nxt = options.size() == 1 ? options.get(0)
                            : options.stream().max(Comparator.comparingLong(o -> turnPriority(from, o))).orElse(options.get(0));
                    if (cur == start && nxt == firstNext) break;
                }
                if (loop.size() >= 4 && cur == start) {
                    double area = Math.abs(polygonArea(loop));
                    if (area > bestArea) { bestArea = area; best = loop; }
                }
            }
        }
        if (best == null) return List.of();

        List<Vec3> out = new ArrayList<>(best.size());
        for (long corner : best) {
            double[] xyz = new double[3];
            xyz[normalAxis] = normalCenter;
            xyz[uAxis] = uOf(corner);
            xyz[vAxis] = vOf(corner);
            out.add(new Vec3(xyz[0], xyz[1], xyz[2]));
        }
        return out;
    }

    private static int coord(Vec3i pos, int axis) {
        return switch (axis) { case 0 -> pos.getX(); case 1 -> pos.getY(); default -> pos.getZ(); };
    }

    private static long key(int u, int v) { return (((long) u) << 32) | (v & 0xFFFFFFFFL); }
    private static int uOf(long k) { return (int) (k >> 32); }
    private static int vOf(long k) { return (int) (k & 0xFFFFFFFFL); }
    private static long edgeKey(long from, long to) { return (from << 32) ^ (to & 0xFFFFFFFFL); }

    private static void addEdge(Map<Long, List<Long>> map, long from, long to) {
        map.computeIfAbsent(from, k -> new ArrayList<>()).add(to);
    }

    private static long turnPriority(long from, long candidate) {
        long du = uOf(candidate) - uOf(from);
        long dv = vOf(candidate) - vOf(from);
        return -(Math.abs(du) * 3 + Math.abs(dv));
    }

    private static double polygonArea(List<Long> loop) {
        double sum = 0.0;
        for (int i = 0; i < loop.size(); i++) {
            long a = loop.get(i), b = loop.get((i + 1) % loop.size());
            sum += (double) uOf(a) * vOf(b) - (double) uOf(b) * vOf(a);
        }
        return sum * 0.5;
    }

    public static Vec3 centroid(List<Vec3> points) {
        double x = 0, y = 0, z = 0;
        for (Vec3 p : points) { x += p.x(); y += p.y(); z += p.z(); }
        double inv = 1.0 / points.size();
        return new Vec3(x * inv, y * inv, z * inv);
    }

    /**
     * Sorts both contours clockwise around the turret-to-barrel axis, aligns the barrel
     * ring's start index to the turret ring, and resamples both to {@link #SEGMENTS}.
     */
    public static MantletLink buildLink(Level level, Result turret, Result barrel) {
        Vec3 axis = barrel.centroid().subtract(turret.centroid());
        if (axis.lengthSqr() < 1.0E-4) axis = new Vec3(0, 1, 0);
        axis = axis.normalize();
        Vec3 ref = Math.abs(axis.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 u = axis.cross(ref).normalize();
        Vec3 v = axis.cross(u).normalize();

        List<Vec3> a = resample(sortByAngle(turret.worldPoints(), turret.centroid(), u, v), SEGMENTS);
        List<Vec3> b = resample(sortByAngle(barrel.worldPoints(), barrel.centroid(), u, v), SEGMENTS);
        int shift = bestAlignment(a, b);

        MantletLink link = new MantletLink(UUID.randomUUID());
        for (int i = 0; i < SEGMENTS; i++) {
            Vec3 wpA = a.get(i);
            Vec3 wpB = b.get((i + shift) % SEGMENTS);
            Vec3 outwardA = radial(wpA, turret.centroid(), axis);
            Vec3 outwardB = radial(wpB, barrel.centroid(), axis);
            link.addTurretPoint(localPoint(level, wpA, outwardA, turret.subLevelId()));
            link.addBarrelPoint(localPoint(level, wpB, outwardB, barrel.subLevelId()));
        }
        return link;
    }

    private static List<Vec3> sortByAngle(List<Vec3> points, Vec3 centroid, Vec3 u, Vec3 v) {
        List<Vec3> sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparingDouble(p -> {
            Vec3 rel = p.subtract(centroid);
            return -Math.atan2(rel.dot(v), rel.dot(u)); // clockwise looking along +axis
        }));
        return sorted;
    }

    private static List<Vec3> resample(List<Vec3> poly, int count) {
        int n = poly.size();
        double[] cum = new double[n + 1];
        for (int i = 0; i < n; i++) cum[i + 1] = cum[i] + poly.get(i).distanceTo(poly.get((i + 1) % n));
        double total = cum[n];
        if (total < 1.0E-5) return new ArrayList<>(poly.subList(0, Math.min(count, n)));

        List<Vec3> out = new ArrayList<>(count);
        int seg = 0;
        for (int k = 0; k < count; k++) {
            double target = total * k / count;
            while (seg < n - 1 && cum[seg + 1] < target) seg++;
            double len = cum[seg + 1] - cum[seg];
            double t = len > 1.0E-8 ? (target - cum[seg]) / len : 0.0;
            out.add(poly.get(seg).lerp(poly.get((seg + 1) % n), t));
        }
        return out;
    }

    private static int bestAlignment(List<Vec3> a, List<Vec3> b) {
        int best = 0;
        double bestErr = Double.MAX_VALUE;
        for (int shift = 0; shift < SEGMENTS; shift++) {
            double err = 0.0;
            for (int i = 0; i < SEGMENTS; i++) {
                err += a.get(i).distanceToSqr(b.get((i + shift) % SEGMENTS));
            }
            if (err < bestErr) { bestErr = err; best = shift; }
        }
        return best;
    }

    private static Vec3 radial(Vec3 p, Vec3 centroid, Vec3 axis) {
        Vec3 rel = p.subtract(centroid);
        Vec3 normal = rel.subtract(axis.scale(rel.dot(axis)));
        return normal.lengthSqr() < 1.0E-6 ? new Vec3(0, 1, 0) : normal.normalize();
    }

    private static MantletPoint localPoint(Level level, Vec3 world, Vec3 worldNormal, UUID subLevelId) {
        Pose3dc pose = subLevelId == null || MantletPoint.WORLD_LEVEL.equals(subLevelId)
                ? null : MantletGeometry.poseFor(level, subLevelId, 1.0F);
        if (pose == null) return new MantletPoint(world, worldNormal, subLevelId);
        Vec3 local = pose.transformPositionInverse(world);
        Vec3 n = pose.transformNormalInverse(worldNormal);
        if (n.lengthSqr() < 1.0E-8) n = worldNormal;
        return new MantletPoint(local, n.normalize(), subLevelId);
    }
}
