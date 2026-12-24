package com.ironnest.addon.content.mantlet;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side 10-node Verlet simulation per canvas strand, with no Sable/Rapier collision
 * queries. Gravity gives natural sag, turret/gun steps inject inertia, barrel elevation
 * compresses the cloth, and a 5-tick damping window absorbs Sable assembly switches so the
 * mantlet never snaps or jerks.
 */
public class MantletPhysics {

    public static final int NODES_PER_STRAND = 10;
    private static final double DT = 1.0 / 60.0;
    private static final double GRAVITY = -7.5;
    private static final double DAMPING = 0.94;
    private static final double JUMP_DAMPING = 0.55;
    private static final int ITERATIONS = 6;
    private static final int JUMP_TICKS = 5;
    private static final double JUMP_THRESHOLD = 1.5;

    private final Map<UUID, State> states = new HashMap<>();

    private static final class Strand {
        final Vec3[] pos = new Vec3[NODES_PER_STRAND];
        final Vec3[] prev = new Vec3[NODES_PER_STRAND];
    }

    private static final class State {
        Strand[] strands = new Strand[0];
        Vec3[] prevTurret = new Vec3[0];
        Vec3[] prevBarrel = new Vec3[0];
        int dampingTicks;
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
            state.dampingTicks = 0;
            for (int i = 0; i < count; i++) state.strands[i] = new Strand();
        }

        // Detect Sable assembly / teleport jumps > 1.5 blocks and damp for 5 ticks.
        boolean jumped = false;
        if (state.hasPrev) {
            for (int i = 0; i < count; i++) {
                if (turret[i].distanceTo(state.prevTurret[i]) > JUMP_THRESHOLD
                        || barrel[i].distanceTo(state.prevBarrel[i]) > JUMP_THRESHOLD) {
                    jumped = true;
                    break;
                }
            }
        }
        if (jumped) state.dampingTicks = JUMP_TICKS;
        boolean damped = state.dampingTicks > 0;
        if (damped) state.dampingTicks--;

        double slack = link.slack();
        for (int i = 0; i < count; i++) {
            Strand strand = state.strands[i];
            Vec3 a = turret[i];
            Vec3 b = barrel[i];
            double dist = Math.max(0.35, a.distanceTo(b));
            double rest = dist * slack / (NODES_PER_STRAND - 1);
            boolean reset = strand.pos[0] == null
                    || (state.hasPrev && (a.distanceTo(state.prevTurret[i]) > 8.0
                        || b.distanceTo(state.prevBarrel[i]) > 8.0));
            if (reset) resetStrand(strand, a, b);

            // Inertia from turret/gun motion; compression shortens sag when the barrel elevates.
            Vec3 tDelta = state.hasPrev && !jumped ? a.subtract(state.prevTurret[i]) : Vec3.ZERO;
            Vec3 bDelta = state.hasPrev && !jumped ? b.subtract(state.prevBarrel[i]) : Vec3.ZERO;
            double compression = 0.0;
            if (state.hasPrev) {
                double oldDist = state.prevTurret[i].distanceTo(state.prevBarrel[i]);
                compression = Math.max(-0.15, Math.min(0.15, (dist - oldDist) * 0.25));
            }

            if (damped || !state.hasPrev) {
                // Smoothly follow endpoints for 5 ticks after a jump instead of snapping.
                for (int n = 1; n < NODES_PER_STRAND - 1; n++) {
                    double t = (double) n / (NODES_PER_STRAND - 1);
                    Vec3 target = a.lerp(b, t).add(new Vec3(0.0, -0.10 * Math.sin(Math.PI * t), 0.0));
                    strand.prev[n] = strand.pos[n] == null ? target : strand.pos[n].lerp(target, 1.0 - JUMP_DAMPING);
                    strand.pos[n] = target;
                }
            } else {
                for (int n = 1; n < NODES_PER_STRAND - 1; n++) {
                    double t = (double) n / (NODES_PER_STRAND - 1);
                    Vec3 pos = strand.pos[n];
                    Vec3 vel = pos.subtract(strand.prev[n]).scale(DAMPING);
                    if (vel.length() > 0.6) vel = vel.normalize().scale(0.6);
                    Vec3 inertia = tDelta.scale(1.0 - t).add(bDelta.scale(t)).scale(0.35);
                    strand.prev[n] = pos;
                    strand.pos[n] = pos.add(vel).add(inertia)
                            .add(new Vec3(0.0, GRAVITY * DT * DT * (1.0 - compression), 0.0));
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
            Vec3 p = a.lerp(b, t).add(new Vec3(0.0, -0.10 * Math.sin(Math.PI * t), 0.0));
            strand.pos[n] = p;
            strand.prev[n] = p;
        }
    }

    public void remove(UUID id) { states.remove(id); }
    public void clear() { states.clear(); }
}
