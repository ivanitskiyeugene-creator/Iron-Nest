package com.ironnest.addon.client;

import net.minecraft.world.phys.Vec3;

/**
 * Verlet chain shared by every core of one cable bundle.
 *
 * <p>One simulation (18 nodes) is integrated per linked pair per frame. The
 * endpoints are pinned to the world-space positions of the two anchors; because
 * the interior nodes keep their previous positions, motion of a Sable sub-level
 * naturally produces sag, swing and inertia without simulating 5 separate ropes.
 */
public final class CableBundlePhysics {
    public static final int NODES = 18;
    private static final double FIXED_DT = 1.0 / 60.0;
    private static final double GRAVITY = -14.0;
    private static final double DAMPING = 0.985;
    private static final int CONSTRAINT_ITERATIONS = 6;
    private static final double MAX_STEP_SECONDS = 0.25;

    private final Vec3[] current = new Vec3[NODES];
    private final Vec3[] previous = new Vec3[NODES];
    private double accumulator;
    private long lastTimeNanos;
    private boolean initialized;

    public Vec3[] update(Vec3 a, Vec3 b, long nowNanos) {
        double distance = a.distanceTo(b);
        double restLength = distance * (1.0 + slack(distance));
        double segmentLength = restLength / (NODES - 1);

        if (!initialized || distance > 64.0 || lastTimeNanos == 0L) {
            initialize(a, b, distance);
            lastTimeNanos = nowNanos;
            return current;
        }

        double frameDt = (nowNanos - lastTimeNanos) * 1e-9;
        lastTimeNanos = nowNanos;
        if (frameDt <= 0.0 || frameDt > MAX_STEP_SECONDS) {
            accumulator = 0.0;
            return current;
        }

        accumulator = Math.min(accumulator + frameDt, FIXED_DT * 3.0);
        while (accumulator >= FIXED_DT) {
            step(a, b, FIXED_DT, segmentLength);
            accumulator -= FIXED_DT;
        }
        return current;
    }

    private static double slack(double distance) {
        return Math.min(0.45, 0.05 + distance * 0.01);
    }

    private void initialize(Vec3 a, Vec3 b, double distance) {
        double sag = Math.min(2.5, distance * 0.12);
        for (int i = 0; i < NODES; i++) {
            double t = (double) i / (NODES - 1);
            Vec3 point = a.lerp(b, t).add(new Vec3(0.0, -Math.sin(Math.PI * t) * sag, 0.0));
            current[i] = point;
            previous[i] = point;
        }
        initialized = true;
        accumulator = 0.0;
    }

    private void step(Vec3 a, Vec3 b, double dt, double segmentLength) {
        Vec3 gravityStep = new Vec3(0.0, GRAVITY * dt * dt, 0.0);
        for (int i = 1; i < NODES - 1; i++) {
            Vec3 point = current[i];
            Vec3 velocity = point.subtract(previous[i]).scale(DAMPING);
            previous[i] = point;
            current[i] = point.add(velocity).add(gravityStep);
        }
        current[0] = a;
        current[NODES - 1] = b;

        for (int iteration = 0; iteration < CONSTRAINT_ITERATIONS; iteration++) {
            for (int i = 0; i < NODES - 1; i++) {
                Vec3 delta = current[i + 1].subtract(current[i]);
                double length = delta.length();
                if (length < 1e-6) continue;
                Vec3 correction = delta.scale((length - segmentLength) / length);
                if (i == 0) {
                    current[i + 1] = current[i + 1].subtract(correction);
                } else if (i == NODES - 2) {
                    current[i] = current[i].add(correction);
                } else {
                    current[i] = current[i].add(correction.scale(0.5));
                    current[i + 1] = current[i + 1].subtract(correction.scale(0.5));
                }
            }
            current[0] = a;
            current[NODES - 1] = b;
        }
    }
}
