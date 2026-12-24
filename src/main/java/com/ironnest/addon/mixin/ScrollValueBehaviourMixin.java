package com.ironnest.addon.mixin;

import com.simibubi.create.content.kinetics.motor.KineticScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

/** Shows half-RPM values on the Creative Motor's in-world wrench display. */
@Mixin(ScrollValueBehaviour.class)
public abstract class ScrollValueBehaviourMixin {
    @Shadow
    public int value;

    @Inject(method = "formatValue", at = @At("HEAD"), cancellable = true)
    private void ironNested$formatHalfRpmValue(CallbackInfoReturnable<String> cir) {
        if ((Object) this instanceof KineticScrollValueBehaviour) {
            double rpm = Math.abs(value) * 0.5;
            cir.setReturnValue(rpm == Math.floor(rpm)
                    ? String.valueOf((long) rpm)
                    : String.format(Locale.ROOT, "%.1f", rpm));
        }
    }
}
