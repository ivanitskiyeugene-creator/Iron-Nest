package com.ironnest.addon.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Shift/Ctrl fine scrolling on the half-RPM Creative Motor board.
 *
 * <p>Create's original screen only reacts to Shift with a coarse milestone
 * interval. Our board uses {@code maxValue = 512} half-RPM units; holding Shift
 * or Ctrl steps by 1 unit (0.5 RPM), otherwise by 2 units (1 RPM).
 */
@Mixin(ValueSettingsScreen.class)
public abstract class ValueSettingsScreenMixin {
    @Shadow
    private ValueSettingsBoard board;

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

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void ironNested$fineHalfRpmScroll(double mouseX, double mouseY,
                                              double scrollX, double scrollY,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (this.board.maxValue() != 512) return; // not the Creative Motor board

        long window = Minecraft.getInstance().getWindow().getWindow();
        boolean fine = InputConstants.isKeyDown(window, InputConstants.KEY_LSHIFT)
                || InputConstants.isKeyDown(window, InputConstants.KEY_RSHIFT)
                || InputConstants.isKeyDown(window, InputConstants.KEY_LCONTROL)
                || InputConstants.isKeyDown(window, InputConstants.KEY_RCONTROL);
        int step = fine ? 1 : 2;

        ValueSettings hovered = this.getClosestCoordinate((int) mouseX, (int) mouseY);
        int next = Mth.clamp(hovered.value() + (int) Math.signum(scrollY) * step, 0, this.board.maxValue());
        if (next == hovered.value()) {
            cir.setReturnValue(true);
            return;
        }
        this.setCursor(this.getCoordinateOfValue(hovered.row(), next));
        cir.setReturnValue(true);
    }
}
