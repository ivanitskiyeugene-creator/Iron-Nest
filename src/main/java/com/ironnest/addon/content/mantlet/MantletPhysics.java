package com.ironnest.addon.content.mantlet;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side Verlet cloth physics for the six canvas strands of a gun mantlet.
 * Ten nodes per strand; no Sable or Rapier collision queries — only gravity sag,
 * inertia from turret / gun steps, stretch on barrel elevation, and a push-out
 * constraint against the barrel cylinder.
 */
public class MantletPhysics {

    public static final int NODES_PER_STRAND = 10;
    private static final double DT = 1.0 / 60.0;
    private static final double GRAVITY = -11.0;
    private static final double DAMPING = 0.985;
    private static final int ITERATIONS = 6;
    private static final double MAX_STEP = 5.0;

    private final Map<UUID, State> states = new HashMap<>();

    private static final class Strand {
        final Vec3[] pos = new Vec3[NODES_PER_STRAND];
        final Vec3[] prev = new Vec3[NODES_PER_STRAND];
        boolean initialized;
    }

    private static final class State {
        final Strand[] strands = new Strand[MantletLink.POINT_COUNT];
        final Vec3[] prevTurret = new Vec3[MantletLink.POINT_COUNT];
        final Vec3[] prevBarrel = new Vec3[MantletLink.POINT_COUNT];
        final Vec3[] prevTurretVel = new Vec3[MantletLink.POINT_COUNT];
        final Vec3[] prevBarrelVel = new Vec3[MantletLink.POINT_COUNT];
        boolean hasPrev;

        State() {
            for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
                strands[i] = new Strand();
                prevTurretVel[i] = Vec3.ZERO;
                prevBarrelVel[i] = Vec3.ZERO;
            }
        }
    }

    public Vec3[][] nodes(Level level, MantletLink link, float partialTick) {
        State state = states.computeIfAbsent(link.getId(), id -> new State());
        Vec3[] turret = new Vec3[MantletLink.POINT_COUNT];
        Vec3[] barrel = new Vec3[MantletLink.POINT_COUNT];
        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            turret[i] = MantletGeometry.toWorld(level, link.turretPoints().get(i), partialTick);
            barrel[i] = MantletGeometry.toWorld(level, link.barrelPoints().get(i), partialTick);
        }
        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            if (turret[i] == null || barrel[i] == null) return null;
        }

        Vec3[] turretVel = new Vec3[MantletLink.POINT_COUNT];
        Vec3[] barrelVel = new Vec3[MantletLink.POINT_COUNT];
        if (state.hasPrev) {
            for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
                turretVel[i] = turret[i].subtract(state.prevTurret[i]).scale(1.0 / DT);
                barrelVel[i] = barrel[i].subtract(state.prevBarrel[i]).scale(1.0 / DT);
                if (turretVel[i].length() > MAX_STEP / DT) turretVel[i] = turretVel[i].normalize().scale(MAX_STEP / DT);
                if (barrelVel[i].length() > MAX_STEP / DT) barrelVel[i] = barrelVel[i].normalize().scale(MAX_STEP / DT);
            }
        }

        Vec3 axis = MantletGeometry.barrelAxis(level, link, partialTick);
        Vec3 center = MantletGeometry.barrelCenter(level, link, partialTick);
        double radius = MantletGeometry.barrelRadius(level, link, center, axis, partialTick) * 0.92;
        double slack = link.slack();

        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            Strand strand = state.strands[i];
            Vec3 a = turret[i];
            Vec3 b = barrel[i];
            double dist = Math.max(0.4, a.distanceTo(b));
            double rest = dist * slack / (NODES_PER_STRAND - 1);

            if (!strand.initialized || dist > 64.0) {
                resetStrand(strand, a, b);
            } else {
                // Inertia from turret / barrel translation + impulse from velocity changes
                // (sudden steps, turret traverse, barrel elevation).
                Vec3 tAccel = state.hasPrev ? turretVel[i].subtract(state.prevTurretVel[i]).scale(0.35) : Vec3.ZERO;
                Vec3 bAccel = state.hasPrev ? barrelVel[i].subtract(state.prevBarrelVel[i]).scale(0.35) : Vec3.ZERO;
                for (int n = 1; n < NODES_PER_STRAND - 1; n++) {
                    double f = (double) n / (NODES_PER_STRAND - 1);
                    Vec3 pos = strand.pos[n];
                    Vec3 vel = pos.subtract(strand.prev[n]).scale(DAMPING);
                    Vec3 inertia = tAccel.scale(1.0 - f).add(bAccel.scale(f));
                    Vec3 next = pos.add(vel).add(inertia.scale(DT * DT));
                    next = next.add(new Vec3(0.0, GRAVITY * DT * DT, 0.0));
                    strand.prev[n] = pos;
                    strand.pos[n] = next;
                }
            }

            strand.pos[0] = a;
            strand.prev[0] = a;
            strand.pos[NODES_PER_STRAND - 1] = b;
            strand.prev[NODES_PER_STRAND - 1] = b;

            for (int iter = 0; iter < ITERATIONS; iter++) {
                for (int n = 0; n < NODES_PER_STRAND - 1; n++) {
                    Vec3 p = strand.pos[n];
                    Vec3 q = strand.pos[n + 1];
                    Vec3 diff = q.subtract(p);
                    double len = diff.length();
                    if (len < 1.0E-6) continue;
                    double correction = (len - rest) / len * 0.5;
                    Vec3 shift = diff.scale(correction);
                    if (n > 0) strand.pos[n] = p.add(shift);
                    if (n + 1 < NODES_PER_STRAND - 1) strand.pos[n + 1] = q.subtract(shift);
                }
                // Push interior nodes out of the barrel cylinder.
                for (int n = 1; n < NODES_PER_STRAND - 1; n++) {
                    Vec3 p = strand.pos[n];
                    Vec3 rel = p.subtract(center);
                    double along = rel.dot(axis);
                    Vec3 radial = rel.subtract(axis.scale(along));
                    double r = radial.length();
                    if (r < radius) {
                        Vec3 outward = r > 1.0E-5 ? radial.scale(1.0 / r) : new Vec3(0, 1, 0);
                        strand.pos[n] = center.add(axis.scale(along)).add(outward.scale(radius));
                    }
                }
            }
        }

        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            state.prevTurret[i] = turret[i];
            state.prevBarrel[i] = barrel[i];
            state.prevTurretVel[i] = turretVel[i];
            state.prevBarrelVel[i] = barrelVel[i];
        }
        state.hasPrev = true;

        Vec3[][] out = new Vec3[MantletLink.POINT_COUNT][NODES_PER_STRAND];
        for (int i = 0; i < MantletLink.POINT_COUNT; i++) {
            System.arraycopy(state.strands[i].pos, 0, out[i], 0, NODES_PER_STRAND);
        }
        return out;
    }

    private static void resetStrand(Strand strand, Vec3 a, Vec3 b) {
        for (int n = 0; n < NODES_PER_STRAND; n++) {
            double t = (double) n / (NODES_PER_STRAND - 1);
            Vec3 p = a.lerp(b, t).add(new Vec3(0.0, -0.25 * Math.sin(Math.PI * t), 0.0));
            strand.pos[n] = p;
            strand.prev[n] = p;
        }
        strand.initialized = true;
    }

    public void remove(UUID id) {
        states.remove(id);
    }

    public void clear() {
        states.clear();
    }
}
