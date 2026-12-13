package com.phantom.addon.christmasgift.util;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

/**
 * Scans the 8 cardinal and diagonal highway axes for paved obsidian/bedrock floors.
 */
public final class HighwayDetector {
    private HighwayDetector() {}

    public enum Highway {
        NONE(Float.NaN, 0, 0),
        AUTO(Float.NaN, 0, 0),
        PLUS_Z(0f, 0, 1),
        MINUS_X_PLUS_Z(45f, -1, 1),
        MINUS_X(90f, -1, 0),
        MINUS_X_MINUS_Z(135f, -1, -1),
        MINUS_Z(180f, 0, -1),
        PLUS_X_MINUS_Z(225f, 1, -1),
        PLUS_X(270f, 1, 0),
        PLUS_X_PLUS_Z(315f, 1, 1);

        public final float yaw;
        public final int dx;
        public final int dz;

        Highway(float yaw, int dx, int dz) {
            this.yaw = yaw;
            this.dx = dx;
            this.dz = dz;
        }

        public boolean isAxis() {
            return !Float.isNaN(yaw);
        }
    }

    private static final Highway[] AXES = {
            Highway.PLUS_Z, Highway.MINUS_X_PLUS_Z,
            Highway.MINUS_X, Highway.MINUS_X_MINUS_Z,
            Highway.MINUS_Z, Highway.PLUS_X_MINUS_Z,
            Highway.PLUS_X, Highway.PLUS_X_PLUS_Z
    };

    public static Highway detect(MinecraftClient mc, int scanRange, int targetY) {
        if (mc.player == null || mc.world == null) return Highway.NONE;

        BlockPos center = mc.player.getBlockPos().withY(targetY - 1);
        int[] scores = new int[AXES.length];

        for (int i = 0; i < AXES.length; i++) {
            Highway axis = AXES[i];
            int score = 0;
            for (int step = 1; step <= scanRange; step++) {
                BlockPos checkPos = center.add(axis.dx * step, 0, axis.dz * step);
                BlockState state = mc.world.getBlockState(checkPos);
                if (state.isOf(Blocks.OBSIDIAN) || state.isOf(Blocks.BEDROCK)) {
                    score++;
                }
            }
            scores[i] = score;
        }

        int maxScore = 0;
        Highway best = Highway.NONE;
        float currentAxisYaw = nearestAxisYaw(mc.player.getYaw());

        for (int i = 0; i < AXES.length; i++) {
            if (scores[i] > maxScore) {
                maxScore = scores[i];
                best = AXES[i];
            } else if (scores[i] == maxScore && maxScore > 0) {
                float diffNew = Math.abs(MathHelper.wrapDegrees(AXES[i].yaw - currentAxisYaw));
                float diffOld = Math.abs(MathHelper.wrapDegrees(best.yaw - currentAxisYaw));
                if (diffNew < diffOld) {
                    best = AXES[i];
                }
            }
        }

        if (maxScore < Math.max(2, scanRange / 5)) {
            return Highway.NONE;
        }
        return best;
    }

    public static float nearestAxisYaw(float yaw) {
        float snapped = Math.round(yaw / 45.0f) * 45.0f;
        float mod = snapped % 360.0f;
        return mod < 0f ? mod + 360.0f : mod;
    }
}
