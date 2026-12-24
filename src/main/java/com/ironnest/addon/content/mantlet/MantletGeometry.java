package com.ironnest.addon.content.mantlet;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Resolves mantlet anchor points stored in Sable sub-level local coordinates into world
 * space, and derives the barrel cylinder used by the cloth collision constraint.
 *
 * <p>On the client, sub-level poses are interpolated with {@code partialTick} (using
 * Sable's {@link ClientSubLevel#renderPose(float)} when available) so the canvas and
 * riveted flanges follow turret traverse and barrel elevation smoothly.
 */
public final class MantletGeometry {

    private MantletGeometry() {}

    /** Returns the pose for a sub-level UUID, or {@code null} for the ordinary world / missing sub-level. */
    public static Pose3dc poseFor(Level level, UUID subLevelId, float partialTick) {
        if (subLevelId == null || MantletPoint.WORLD_LEVEL.equals(subLevelId)) return null;
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        SubLevel subLevel = container.getSubLevel(subLevelId);
        if (subLevel == null || subLevel.isRemoved()) return null;

        Pose3dc logical = subLevel.logicalPose();
        Pose3dc last = subLevel.lastPose();
        if (level.isClientSide) {
            if (subLevel instanceof ClientSubLevel clientSubLevel) {
                Pose3dc render = clientSubLevel.renderPose(partialTick);
                if (render != null) return render;
            }
            if (logical != null && last != null) {
                return logical.lerp(last, partialTick, new Pose3d());
            }
            return logical != null ? logical : last;
        }
        return logical != null ? logical : last;
    }

    /** Transforms an exact fractional local mantlet point into world space. */
    public static Vec3 toWorld(Level level, MantletPoint point, float partialTick) {
        if (point == null) return null;
        if (point.isWorld()) return point.localPos();
        Pose3dc pose = poseFor(level, point.subLevelId(), partialTick);
        return pose == null ? null : pose.transformPosition(point.localPos());
    }

    /** Transforms a surface normal stored in sub-level local space into world space. */
    public static Vec3 normalToWorld(Level level, MantletPoint point, float partialTick) {
        if (point == null) return new Vec3(0.0, 1.0, 0.0);
        if (point.isWorld()) return point.normal();
        Pose3dc pose = poseFor(level, point.subLevelId(), partialTick);
        if (pose == null) return point.normal();
        Vec3 normal = pose.transformNormal(point.normal());
        return normal.lengthSqr() < 1.0E-8 ? point.normal() : normal.normalize();
    }

    /** World-space centroid of the six barrel anchor points. */
    public static Vec3 barrelCenter(Level level, MantletLink link, float partialTick) {
        Vec3[] barrel = barrelWorldPoints(level, link, partialTick);
        if (barrel == null) return null;
        double x = 0.0, y = 0.0, z = 0.0;
        for (Vec3 p : barrel) {
            x += p.x();
            y += p.y();
            z += p.z();
        }
        double inv = 1.0 / barrel.length;
        return new Vec3(x * inv, y * inv, z * inv);
    }

    /** Principal axis of the barrel point cloud (independent of which local axis the gun uses). */
    public static Vec3 barrelAxis(Level level, MantletLink link, float partialTick) {
        Vec3[] barrel = barrelWorldPoints(level, link, partialTick);
        if (barrel == null) return new Vec3(0.0, 0.0, 1.0);
        Vec3 center = centroid(barrel);
        Vec3 axis = principalAxis(barrel, center);
        if (axis == null) {
            MantletPoint first = link.barrelPoints().get(0);
            Pose3dc pose = poseFor(level, first.subLevelId(), partialTick);
            if (pose != null) {
                Vec3 localAxis = pose.transformNormal(new Vec3(0.0, 0.0, 1.0));
                if (localAxis.lengthSqr() > 1.0E-8) axis = localAxis.normalize();
            }
        }
        return axis != null ? axis : new Vec3(0.0, 0.0, 1.0);
    }

    /** Mean radial distance of the barrel anchor points from the barrel axis. */
    public static double barrelRadius(Level level, MantletLink link, Vec3 center, Vec3 axis, float partialTick) {
        Vec3[] barrel = barrelWorldPoints(level, link, partialTick);
        if (barrel == null || center == null || axis == null) return 0.35;
        Vec3 unit = axis.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0) : axis.normalize();
        double sum = 0.0;
        for (Vec3 p : barrel) {
            Vec3 rel = p.subtract(center);
            Vec3 radial = rel.subtract(unit.scale(rel.dot(unit)));
            sum += radial.length();
        }
        return Math.max(0.2, sum / barrel.length);
    }

    private static Vec3[] barrelWorldPoints(Level level, MantletLink link, float partialTick) {
        Vec3[] points = new Vec3[link.barrelPoints().size()];
        for (int i = 0; i < points.length; i++) {
            points[i] = toWorld(level, link.barrelPoints().get(i), partialTick);
            if (points[i] == null) return null;
        }
        return points.length > 0 ? points : null;
    }

    private static Vec3 centroid(Vec3[] points) {
        double x = 0.0, y = 0.0, z = 0.0;
        for (Vec3 p : points) {
            x += p.x();
            y += p.y();
            z += p.z();
        }
        double inv = 1.0 / points.length;
        return new Vec3(x * inv, y * inv, z * inv);
    }

    /** Power iteration on the 3x3 covariance matrix to obtain the dominant barrel direction. */
    private static Vec3 principalAxis(Vec3[] points, Vec3 center) {
        double cxx = 0.0, cxy = 0.0, cxz = 0.0, cyy = 0.0, cyz = 0.0, czz = 0.0;
        for (Vec3 p : points) {
            double x = p.x() - center.x();
            double y = p.y() - center.y();
            double z = p.z() - center.z();
            cxx += x * x;
            cxy += x * y;
            cxz += x * z;
            cyy += y * y;
            cyz += y * z;
            czz += z * z;
        }
        if (cxx + cyy + czz < 1.0E-6) return null;
        Vec3 v = new Vec3(1.0, 0.37, 0.21);
        for (int iter = 0; iter < 24; iter++) {
            double x = cxx * v.x() + cxy * v.y() + cxz * v.z();
            double y = cxy * v.x() + cyy * v.y() + cyz * v.z();
            double z = cxz * v.x() + cyz * v.y() + czz * v.z();
            double len = Math.sqrt(x * x + y * y + z * z);
            if (len < 1.0E-9) return null;
            v = new Vec3(x / len, y / len, z / len);
        }
        return v;
    }
}
