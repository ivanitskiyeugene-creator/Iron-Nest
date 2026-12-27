package com.ironnest.sablecache.mixin;

import com.ironnest.sablecache.cache.AssemblyContext;
import com.ironnest.sablecache.cache.SubLevelPhysicsSystemAccess;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Branch V: suppress per-block mass updates and 7x native collider calls during cached assembly. */
@Mixin(SubLevelPhysicsSystem.class)
public abstract class SubLevelPhysicsSystemMixin
        implements SubLevelPhysicsSystemAccess {

    @Shadow
    private PhysicsChunkTicketManager ticketManager;

    @Shadow
    private ServerLevel level;

    @Override
    public void sableCache$addTicket(SectionPos pos) {
        this.ticketManager.addTicketForSection(this.level, pos);
    }

    @Inject(method = "handleBlockChange", at = @At("HEAD"), cancellable = true)
    private void sableCache$skipPerBlockWork(SectionPos sectionPos, LevelChunkSection section,
                                             int localX, int localY, int localZ,
                                             BlockState oldState, BlockState newState,
                                             CallbackInfo ci) {
        AssemblyContext ctx = AssemblyContext.current();
        if (ctx != null && ctx.isCached()) {
            ci.cancel();
        }
    }
}
