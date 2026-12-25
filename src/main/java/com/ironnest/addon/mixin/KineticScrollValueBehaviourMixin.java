package com.ironnest.addon.mixin;

import com.ironnest.addon.client.FineControl;
import com.simibubi.create.content.kinetics.motor.KineticScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

/**
 * 0.5 RPM fine control on the Creative Motor without changing Create's GUI width.
 *
 * <p>The stored integer stays in half-RPM units ([-512, 512]), while the value board keeps
 * Create's original 0..256 scale and 32-unit milestone spacing. Holding Ctrl while
 * confirming the board subtracts 0.5 RPM from the selected integer, giving 0.5 RPM steps
 * and a 0.5 RPM minimum.
 */
@Mixin(KineticScrollValueBehaviour.class)
public abstract class KineticScrollValueBehaviourMixin extends ScrollValueBehaviour {
    protected KineticScrollValueBehaviourMixin(Component label, SmartBlockEntity blockEntity,
                                               ValueBoxTransform slotPositioning) {
        super(label, blockEntity, slotPositioning);
    }

    @Inject(method = "getValueSettings", at = @At("HEAD"), cancellable = true)
    private void ironNested$halfRpmValueSettings(CallbackInfoReturnable<ValueSettings> cir) {
        cir.setReturnValue(new ValueSettings(value < 0 ? 0 : 1,
                Math.max(1, (Math.abs(value) + 1) / 2)));
    }

    @Inject(method = "setValueSettings", at = @At("HEAD"), cancellable = true)
    private void ironNested$allowHalfRpm(Player player, ValueSettings settings, boolean ctrlDown,
                                         CallbackInfo ci) {
        // Board value k is k RPM; Ctrl selects k - 0.5 RPM (and 0.5 RPM at k = 1).
        int magnitude = Math.max(1, Math.min(512, Math.max(1, settings.value()) * 2 - (ctrlDown ? 1 : 0)));
        int signed = settings.row() == 0 ? -magnitude : magnitude;
        if (this.value == signed) return;
        this.playFeedbackSound(this);
        this.setValue(signed);
        ci.cancel();
    }

    @Inject(method = "formatSettings", at = @At("HEAD"), cancellable = true)
    private void ironNested$formatHalfRpm(ValueSettings settings,
                                          CallbackInfoReturnable<MutableComponent> cir) {
        cir.setReturnValue(ironNested$formatValue(settings));
    }

    private MutableComponent ironNested$formatValue(ValueSettings settings) {
        double rpm = FineControl.ctrlHeld()
                ? Math.max(0.5, settings.value() - 0.5)
                : Math.max(1, settings.value());
        String number = rpm == Math.floor(rpm)
                ? String.valueOf((long) rpm)
                : String.format(Locale.ROOT, "%.1f", rpm);
        Component direction = Component.translatable(settings.row() == 0
                ? "create.generic.counter_clockwise"
                : "create.generic.clockwise").withStyle(ChatFormatting.BOLD);
        return Component.literal(number)
                .append(Component.literal(" "))
                .append(Component.translatable("create.generic.unit.rpm"))
                .append(Component.literal(" "))
                .append(direction);
    }
}
