package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.cache.AssemblyContext;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sets the new plot anchor and restores cached mass before any blocks are moved in. */
@Mixin(SubLevelContainer.class)
public abstract class SubLevelContainerMixin {

    @Inject(method = "allocateNewSubLevel", at = @At("RETURN"))
    private void sableCache$afterAllocate(dev.ryanhcode.sable.companion.math.Pose3d pose,
                                          CallbackInfoReturnable<dev.ryanhcode.sable.sublevel.SubLevel> cir) {
        AssemblyContext ctx = AssemblyContext.current();
        if (ctx == null || !ctx.isCached()) return;
        if (!(cir.getReturnValue() instanceof ServerSubLevel serverSubLevel)) return;

        ctx.subLevel = serverSubLevel;
        if (ctx.plotAnchor == null) {
            ctx.plotAnchor = serverSubLevel.getPlot().getCenterBlock().offset(ctx.anchorOffset);
        }
        // ServerSubLevelMixin normally restores mass during onSubLevelAdded.
        // Only build it here when that earlier hook was not available.
        if (ctx.massRestoreEnabled && !ctx.massRestored) serverSubLevel.buildMassTracker();
        SubLevelPhysicsSystem.get(serverSubLevel.getLevel()).getPipeline().onStatsChanged(serverSubLevel);
    }
}
