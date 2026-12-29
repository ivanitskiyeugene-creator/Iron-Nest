package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.cache.AssemblyContext;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A cached assembly starts with the cached self mass. Suppress only the
 * per-block mass deltas; Sable's normal collider update and ticket handling
 * still run for every moved block.
 */
@Mixin(SubLevelPhysicsSystem.class)
public abstract class SubLevelPhysicsSystemMixin {

    @Inject(method = "updateMassDataFromBlockChange", at = @At("HEAD"), cancellable = true)
    private void sableCache$skipCachedMassDelta(SubLevel subLevel, BlockPos globalBlockPos,
                                                BlockState oldState, BlockState newState,
                                                boolean notifyPipeline, CallbackInfo ci) {
        AssemblyContext ctx = AssemblyContext.current();
        if (ctx != null && ctx.isCached() && ctx.massRestoreEnabled && subLevel == ctx.subLevel) {
            ci.cancel();
        }
    }
}
