package com.ironnest.addon.mixin;

import com.ironnest.addon.client.FineControl;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsPacket;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ctrl + mouse wheel steps the Creative Motor speed by 0.5 RPM while keeping
 * Create's original 0..256 board and GUI width.
 */
@Mixin(ValueSettingsScreen.class)
public abstract class ValueSettingsScreenMixin {
    @Shadow
    private ValueSettingsBoard board;

    @Shadow
    private BlockPos pos;

    @Shadow
    private int netId;

    @Shadow
    private ValueSettings getClosestCoordinate(int mouseX, int mouseY) {
        throw new AbstractMethodError();
    }

    @Shadow
    private Vec2 getCoordinateOfValue(int row, int value) {
        throw new AbstractMethodError();
    }

    @Shadow
    private void setCursor(Vec2 pos) {
        throw new AbstractMethodError();
    }

    @Shadow
    private void onClose() {
        throw new AbstractMethodError();
    }

    @Unique
    private int ironNested$scrolledHalfRpm = -1;

    @Unique
    private int ironNested$scrolledRow = 1;

    private boolean ironNested$isMotorBoard() {
        return this.board.maxValue() == 256 && this.board.milestoneInterval() == 32;
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void ironNested$fineHalfRpmScroll(double mouseX, double mouseY,
                                              double scrollX, double scrollY,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (!ironNested$isMotorBoard() || !FineControl.ctrlHeld()) return;

        ValueSettings hovered = this.getClosestCoordinate((int) mouseX, (int) mouseY);
        int next = Mth.clamp(hovered.value() * 2 + (int) Math.signum(scrollY), 1, 512);
        this.ironNested$scrolledHalfRpm = next;
        this.ironNested$scrolledRow = hovered.row();
        this.setCursor(this.getCoordinateOfValue(hovered.row(), next / 2));
        cir.setReturnValue(true);
    }

    @Inject(method = "saveAndClose", at = @At("HEAD"), cancellable = true)
    private void ironNested$saveHalfRpm(double mouseX, double mouseY, CallbackInfo ci) {
        int halfRpm = this.ironNested$scrolledHalfRpm;
        this.ironNested$scrolledHalfRpm = -1;
        if (halfRpm < 0 || !ironNested$isMotorBoard() || !FineControl.ctrlHeld()) return;
        if (Math.abs(this.getCoordinateOfValue(this.ironNested$scrolledRow, halfRpm / 2).x - mouseX) > 4.0f) return;

        CatnipServices.NETWORK.sendToServer(new ValueSettingsPacket(
                this.pos, this.ironNested$scrolledRow, halfRpm / 2, null, null,
                Direction.UP, (halfRpm & 1) == 1, this.netId));
        this.onClose();
        ci.cancel();
    }
}
