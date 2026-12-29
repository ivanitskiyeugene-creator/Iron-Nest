package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.cache.AssemblyContext;
import com.ironnest.sablecache.cache.CachedSubLevelData;
import dev.ryanhcode.sable.api.physics.mass.MassTracker;
import dev.ryanhcode.sable.api.physics.mass.MergedMassTracker;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Branch V: inject cached mass / center of mass / inertia instead of rescanning the plot. */
@Mixin(ServerSubLevel.class)
public abstract class ServerSubLevelMixin {

    @Shadow
    private MergedMassTracker massTracker;

    @Inject(method = "buildMassTracker", at = @At("HEAD"), cancellable = true)
    private void sableCache$restoreMassTracker(CallbackInfo ci) {
        AssemblyContext ctx = AssemblyContext.current();
        if (ctx == null || !ctx.isCached() || !ctx.massRestoreEnabled) return;

        ServerSubLevel self = (ServerSubLevel) (Object) this;
        if (ctx.subLevel != null && ctx.subLevel != self) return;
        if (ctx.subLevel == null) ctx.subLevel = self;
        if (ctx.plotAnchor == null) {
            // onSubLevelAdded builds mass before allocateNewSubLevel returns.
            // Initialize the predicted anchor here, not in a later RETURN hook.
            ctx.plotAnchor = self.getPlot().getCenterBlock().offset(ctx.anchorOffset);
        }

        CachedSubLevelData data = ctx.cachedData;
        ctx.massRestored = true;
        MassTracker tracker = new MassTracker();
        MassTrackerAccessor accessor = (MassTrackerAccessor) (Object) tracker;
        accessor.sableCache$setMass(data.mass());
        accessor.sableCache$setInverseMass(data.mass() == 0.0 ? 0.0 : 1.0 / data.mass());
        Matrix3d inertia = new Matrix3d(data.inertiaTensor());
        accessor.sableCache$setInertiaTensor(inertia);
        accessor.sableCache$setInverseInertiaTensor(new Matrix3d(inertia).invert());
        Vector3d offset = data.centerOfMassOffset();
        accessor.sableCache$setCenterOfMass(new Vector3d(
                ctx.plotAnchor.getX() + offset.x,
                ctx.plotAnchor.getY() + offset.y,
                ctx.plotAnchor.getZ() + offset.z));

        this.massTracker = new MergedMassTracker((ServerSubLevel) (Object) this, tracker);
        ci.cancel();
    }
}
