package com.ironnest.sablecache.mixin;

import dev.ryanhcode.sable.api.physics.mass.MassTracker;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Gives the cache direct access to Sable's mass tracker fields for instant restore. */
@Mixin(MassTracker.class)
public interface MassTrackerAccessor {

    @Accessor("mass")
    void sableCache$setMass(double mass);

    @Accessor("inertiaTensor")
    void sableCache$setInertiaTensor(Matrix3d inertiaTensor);

    @Accessor("inverseMass")
    void sableCache$setInverseMass(double inverseMass);

    @Accessor("inverseInertiaTensor")
    void sableCache$setInverseInertiaTensor(Matrix3d inverseInertiaTensor);

    @Accessor("centerOfMass")
    void sableCache$setCenterOfMass(Vector3d centerOfMass);
}
