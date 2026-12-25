package com.ironnest.addon.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

/** Shared Ctrl-state check for half-RPM fine control on the Creative Motor board. */
public final class FineControl {

    private FineControl() {}

    public static boolean ctrlHeld() {
        if (FMLEnvironment.dist != Dist.CLIENT) return false;
        return Client.ctrlHeld();
    }

    private static final class Client {
        static boolean ctrlHeld() {
            long window = net.minecraft.client.Minecraft.getInstance().getWindow().getWindow();
            return InputConstants.isKeyDown(window, InputConstants.KEY_LCONTROL)
                    || InputConstants.isKeyDown(window, InputConstants.KEY_RCONTROL);
        }
    }
}
