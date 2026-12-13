package com.phantom.addon.christmasgift.util;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Checks whether chunks along a flight heading ahead of the player are loaded.
 */
public final class ChunkLoadAhead {
    private static final double SAMPLE_STEP = 4.0;

    private ChunkLoadAhead() {}

    public static boolean hasUnloadedChunkAhead(ClientWorld level, Vec3d position, Vec3d direction,
                                                double lookAhead) {
        double horizontalLength = direction.horizontalLength();
        if (horizontalLength < 1.0e-4 || lookAhead <= 0.0) return false;

        double directionX = direction.x / horizontalLength;
        double directionZ = direction.z / horizontalLength;
        for (double distance = SAMPLE_STEP; distance <= lookAhead; distance += SAMPLE_STEP) {
            int cx = ChunkSectionPos.getSectionCoord(MathHelper.floor(position.x + directionX * distance));
            int cz = ChunkSectionPos.getSectionCoord(MathHelper.floor(position.z + directionZ * distance));
            if (!level.isChunkLoaded(cx, cz)) return true;
        }
        return false;
    }
}
