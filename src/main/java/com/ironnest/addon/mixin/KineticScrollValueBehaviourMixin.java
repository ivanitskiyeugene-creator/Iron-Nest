package com.ironnest.addon.mixin;

import com.simibubi.create.content.kinetics.motor.KineticScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsFormatter;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Locale;

/**
 * Half-RPM value board for the Creative Motor's speed selector.
 *
 * <p>Create's original board has {@code maxValue = 256} and a hard
 * {@code Math.max(1, ...)} floor of 1 RPM. With half-RPM units the board goes up
 * to 512 (= 256 RPM) and the very same floor becomes 0.5 RPM.
 */
@Mixin(KineticScrollValueBehaviour.class)
public abstract class KineticScrollValueBehaviourMixin extends ScrollValueBehaviour {
    protected KineticScrollValueBehaviourMixin(Component label, SmartBlockEntity blockEntity,
                                               ValueBoxTransform slotPositioning) {
        super(label, blockEntity, slotPositioning);
    }

    @Inject(method = "createBoard", at = @At("HEAD"), cancellable = true)
    private void ironNested$halfRpmBoard(Player player, BlockHitResult hit,
                                         CallbackInfoReturnable<ValueSettingsBoard> cir) {
        cir.setReturnValue(new ValueSettingsBoard(
                Component.translatable("create.kinetics.creative_motor.rotation_speed"),
                512,
                1,
                List.of(
                        Component.literal("CCW").withStyle(ChatFormatting.BOLD),
                        Component.literal("CW").withStyle(ChatFormatting.BOLD)
                ),
                new ValueSettingsFormatter(this::ironNested$formatValue)
        ));
    }

    @Inject(method = "setValueSettings", at = @At("HEAD"), cancellable = true)
    private void ironNested$allowHalfRpm(Player player, ValueSettings settings, boolean ctrlDown,
                                         CallbackInfo ci) {
        // In half-RPM units, magnitude 1 is the new (fractional) minimum of 0.5 RPM.
        int magnitude = Math.max(1, settings.value());
        if (settings.equals(this.getValueSettings())) return;
        this.playFeedbackSound(this);
        this.setValue(settings.row() == 0 ? -magnitude : magnitude);
        ci.cancel();
    }

    @Inject(method = "formatSettings", at = @At("HEAD"), cancellable = true)
    private void ironNested$formatHalfRpm(ValueSettings settings,
                                          CallbackInfoReturnable<MutableComponent> cir) {
        cir.setReturnValue(ironNested$formatValue(settings));
    }

    private MutableComponent ironNested$formatValue(ValueSettings settings) {
        double rpm = Math.max(0.5, Math.abs(settings.value())) * 0.5;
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
