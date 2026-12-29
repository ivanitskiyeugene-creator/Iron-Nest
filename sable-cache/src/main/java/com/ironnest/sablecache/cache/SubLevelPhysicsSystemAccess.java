package com.ironnest.sablecache.cache;

import net.minecraft.core.SectionPos;

/** Implemented via mixin on Sable's SubLevelPhysicsSystem so the assembly mixin can register tickets. */
public interface SubLevelPhysicsSystemAccess {
    void sableCache$addTicket(SectionPos pos);
}
