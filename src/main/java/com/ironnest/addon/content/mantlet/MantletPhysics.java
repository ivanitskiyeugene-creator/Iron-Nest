package com.ironnest.addon.content.mantlet;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side Verlet cloth physics for the canvas gores of a gun mantlet.
 *
 * <p>Strand count follows the link's current ring size (no fixed 6-point assumption),
 * and every world-space point is checked for null before use so unloading a Sable
 * sub-level can never crash the render thread.
 */
public class MantletPhysics {

    public static final int NODES_PER_STRAND = 9;
    private static final double DT = 1.0 / 60.0;
    private static final double GRAVITY = -6.0;
    private static final double DAMPING = 0.92;
    private static final int ITERATIONS = 6;
    private static final double MAX_VELOCITY = 0.65;

    private final Map<UUID, State> states = new HashMap<>();

    private static final class Strand {
        final Vec3[] pos = new Vec3[NODES_PER_STRAND];
        final Vec3[] prev = new Vec3[NODES_PER_STRAND];
    }

    private static final class State {
        Strand[] strands = new Strand[0];
        Vec3[] prevTurret = new Vec3[0];
        Vec3[] prevBarrel = new Vec3[0];
        boolean hasPrev;
    }

    public Vec3[][] nodes(Level level, MantletLink link, float partialTick) {
        int count = Math.min(link.turretPoints().size(), link.barrelPoints().size());
        if (count < MantletLink.MIN_POINTS) return null;

        Vec3[] turret = new Vec3[count];
        Vec3[] barrel = new Vec3[count];
        for (int i = 0; i < count; i++) {
            turret[i] = MantletGeometry.toWorld(level, link.turretPoints().get(i), partialTick);
            barrel[i] = MantletGeometry.toWorld(level, link.barrelPoints().get(i), partialTick);
            if (turret[i] == null || barrel[i] == null) return null;
        }

        State state = states.computeIfAbsent(link.getId(), id -> new State());
        if (state.strands.length != count) {
            state.strands = new Strand[count];
            state.prevTurret = new Vec3[count];
            state.prevBarrel = new Vec3[count];
            state.hasPrev = false;
            for (int i = 0; i < count; i++) state.strands[i] = new Strand();
        }

        Vec3 center = MantletGeometry.barrelCenter(level, link, partialTick);
        Vec3 axis = MantletGeometry.barrelAxis(level, link, partialTick);
        double radius = center == null ? 0.0
                : MantletGeometry.barrelRadius(level, link, center, axis, partialTick) * 0.9;
        double slack = link.slack();

        for (int i = 0; i < count; i++) {
            Strand strand = state.strands[i];
            Vec3 a = turret[i];
            Vec3 b = barrel[i];
            double dist = Math.max(0.35, a.distanceTo(b));
            double rest = dist * slack / (NODES_PER_STRAND - 1);
            boolean jump = state.hasPrev && (turret[i].distanceTo(state.prevTurret[i]) > 8.0
                    || barrel[i].distanceTo(state.prevBarrel[i]) > 8.0
                    || dist > 64.0);

            if (strand.pos[0] == null || jump) {
                resetStrand(strand, a, b);
            } else {
                for (int n = 1; n < NODES_PER_STRAND - 1; n++) {
                    Vec3 pos = strand.pos[n];
                    Vec3 vel = pos.subtract(strand.prev[n]).scale(DAMPING);
                    if (vel.length() > MAX_VELOCITY) vel = vel.normalize().scale(MAX_VELOCITY);
                    strand.prev[n] = pos;
                    strand.pos[n] = pos.add(vel).add(new Vec3(0.0, GRAVITY * DT * DT, 0.0));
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
                    Vec3 shift = diff.scale((len - rest) / len * 0.5);
                    if (n > 0) strand.pos[n] = p.add(shift);
                    if (n + 1 < NODES_PER_STRAND - 1) strand.pos[n + 1] = q.subtract(shift);
                }
                if (center != null && radius > 0.0) {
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
        }

        for (int i = 0; i < count; i++) {
            state.prevTurret[i] = turret[i];
            state.prevBarrel[i] = barrel[i];
        }
        state.hasPrev = true;

        Vec3[][] out = new Vec3[count][NODES_PER_STRAND];
        for (int i = 0; i < count; i++) System.arraycopy(state.strands[i].pos, 0, out[i], 0, NODES_PER_STRAND);
        return out;
    }

    private static void resetStrand(Strand strand, Vec3 a, Vec3 b) {
        for (int n = 0; n < NODES_PER_STRAND; n++) {
            double t = (double) n / (NODES_PER_STRAND - 1);
            Vec3 p = a.lerp(b, t).add(new Vec3(0.0, -0.12 * Math.sin(Math.PI * t), 0.0));
            strand.pos[n] = p;
            strand.prev[n] = p;
        }
    }

    public void remove(UUID id) { states.remove(id); }
    public void clear() { states.clear(); }
}
