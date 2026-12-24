package com.ironnest.addon.mixin;

import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Removes the 1 RPM floor of Create's Creative Motor and allows 0.5 RPM steps.
 *
 * <p>Create stores the motor speed as an {@code int} in RPM with a range of
 * {@code [-256, 256]} and an initial value of {@code 16}. This mixin re-scales
 * the stored integer into half-RPM units: {@code [-512, 512]} with a default of
 * {@code 32} (= 16 RPM). The smallest non-zero magnitude ({@code 1}) is now
 * 0.5 RPM, and {@link #ironNested$halfRpmSpeed} scales the reported speed back
 * down by 0.5 so kinetics, peripherals and displays stay consistent.
 */
@Mixin(CreativeMotorBlockEntity.class)
public abstract class CreativeMotorBlockEntityMixin {
    @Shadow
    private ScrollValueBehaviour generatedSpeed;

    @Unique
    private boolean ironNested$halfRpmApplied;

    @Inject(method = "addBehaviours", at = @At("TAIL"))
    private void ironNested$halfRpmRange(List<BlockEntityBehaviour> behaviours, CallbackInfo ci) {
        if (ironNested$halfRpmApplied) return;
        ironNested$halfRpmApplied = true;

        // [-256, 256] RPM -> [-512, 512] half-RPM units.
        this.generatedSpeed.between(-512, 512);
        int original = this.generatedSpeed.getValue();
        this.generatedSpeed.setValue(original == 16 ? 32 : original * 2);
    }

    @Inject(method = "getGeneratedSpeed", at = @At("RETURN"), cancellable = true)
    private void ironNested$halfRpmSpeed(CallbackInfoReturnable<Float> cir) {
        float speed = cir.getReturnValue();
        if (speed != 0.0f) {
            cir.setReturnValue(speed * 0.5f);
        }
    }
}
