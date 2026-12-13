package com.phantom.api;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

public interface SpeedMineApi {
   boolean isEnabled();

   boolean silentBreakBlock(BlockPos var1, double var2);

   boolean silentBreakBlock(BlockPos var1, Direction var2, double var3);

   boolean alreadyBreaking(BlockPos var1);

   boolean inBreakRange(BlockPos var1);

   BlockPos getDelayedDestroyBlockPos();

   BlockPos getRebreakBlockPos();
}
