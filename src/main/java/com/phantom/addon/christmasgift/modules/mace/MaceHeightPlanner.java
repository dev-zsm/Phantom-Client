package com.phantom.addon.christmasgift.modules.mace;

import com.phantom.addon.christmasgift.compat.McCompat;

import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Selects optimal strike coordinates and clear drop columns above a target.
 */
public final class MaceHeightPlanner {
    private static final double MIN_FLOOR_GAP = 0.25;
    private static final double[] DIRECT_HEIGHTS = {0.75, 0.40, 1.15};
    private static final double[] PHASE_DIRECT_HEIGHTS = {0.75, 0.40, 1.15, -2.15, -2.95, -3.75};
    private static final double[] SIDE_RADII = {1.05, 1.80};
    private static final double[] SIDE_HEIGHTS = {0.55, 0.95, 0.15};
    private static final double[] PHASE_SIDE_HEIGHTS = {0.55, 0.95, 0.15, -2.15, -3.05};
    private static final double[][] DIRS = {
            {1.0, 0.0}, {-1.0, 0.0}, {0.0, 1.0}, {0.0, -1.0},
            {0.70710678, 0.70710678}, {0.70710678, -0.70710678},
            {-0.70710678, 0.70710678}, {-0.70710678, -0.70710678}
    };

    public record StrikeTarget(Vec3d strikePos, Vec3d aimPoint, double clearDrop) {}

    private MaceHeightPlanner() {}

    static Vec3d receivedPos(Entity entity) {
        var interp = entity.getInterpolator();
        if (interp != null && interp.isInterpolating()) {
            Vec3d p = McCompat.getInterpolationPosition(interp);
            if (Double.isFinite(p.lengthSquared())) return p;
        }
        return entity.getEntityPos();
    }

    public static StrikeTarget findStrikeSpot(ClientPlayerEntity self, LivingEntity target, double desiredDrop,
                                              boolean allowPhase, boolean capNetherRoof) {
        ClientWorld level = (ClientWorld) self.getEntityWorld();
        Box unit = self.getDimensions(EntityPose.STANDING).getBoxAt(Vec3d.ZERO);
        double eyeH = self.getEyeHeight(EntityPose.STANDING);
        double maxAllowedFootY = (capNetherRoof && level.getDimension().hasCeiling() && self.getY() < 127.5)
                ? 125.15 : Double.POSITIVE_INFINITY;

        Box visualBox = target.getBoundingBox();
        Vec3d rec = receivedPos(target);
        Vec3d motion = target.getEntityPos().subtract(target.getLastRenderPos());
        if (target.isOnGround()) motion = new Vec3d(motion.x, 0.0, motion.z);
        if (!Double.isFinite(motion.lengthSquared()) || motion.lengthSquared() > 144.0) motion = Vec3d.ZERO;
        Box serverBox = visualBox.offset(rec.subtract(target.getEntityPos())).offset(motion.multiply(0.35));

        Vec3d base = new Vec3d(
                0.5 * (visualBox.minX + visualBox.maxX) * 0.35 + 0.5 * (serverBox.minX + serverBox.maxX) * 0.65,
                0.35 * visualBox.minY + 0.65 * serverBox.minY,
                0.5 * (visualBox.minZ + visualBox.maxZ) * 0.35 + 0.5 * (serverBox.minZ + serverBox.maxZ) * 0.65);

        double[] directOffsets = allowPhase ? PHASE_DIRECT_HEIGHTS : DIRECT_HEIGHTS;
        double[] sideOffsets = allowPhase ? PHASE_SIDE_HEIGHTS : SIDE_HEIGHTS;

        StrikeTarget best = tryColumnsFast(self, level, unit, eyeH, base.x, base.y, base.z, directOffsets,
                visualBox, serverBox, desiredDrop, allowPhase, maxAllowedFootY, null);
        if (best != null && best.clearDrop() >= Math.min(desiredDrop - 0.5, 24.0)) return best;

        for (double r : SIDE_RADII) {
            for (double[] d : DIRS) {
                best = tryColumnsFast(self, level, unit, eyeH, base.x + d[0] * r, base.y, base.z + d[1] * r, sideOffsets,
                        visualBox, serverBox, desiredDrop, allowPhase, maxAllowedFootY, best);
                if (best != null && best.clearDrop() >= Math.min(desiredDrop - 0.5, 24.0)) return best;
            }
        }
        return best;
    }

    private static StrikeTarget tryColumnsFast(ClientPlayerEntity self, ClientWorld level, Box unit, double eyeH,
                                               double cx, double baseY, double cz, double[] offsets,
                                               Box visualBox, Box serverBox, double desiredDrop,
                                               boolean allowPhase, double maxAllowedFootY, StrikeTarget currentBest) {
        StrikeTarget best = currentBest;
        for (double oy : offsets) {
            Vec3d strike = new Vec3d(cx, baseY + oy, cz);
            if (strike.y > maxAllowedFootY - 2.0) continue;
            Vec3d eye = new Vec3d(strike.x, strike.y + eyeH, strike.z);
            if (visualBox.squaredMagnitude(eye) > 2.65 * 2.65) continue;
            if (serverBox.squaredMagnitude(eye) > 3.60 * 3.60) continue;
            if (!boxClear(self, level, unit.offset(strike))) continue;
            if (!allowPhase && !boxClear(self, level, unit.offset(strike.x, strike.y - MIN_FLOOR_GAP, strike.z))) continue;

            double cappedDrop = Math.min(desiredDrop, maxAllowedFootY - strike.y);
            if (cappedDrop < 2.0) continue;
            double clearDrop = scanVerticalAirColumn(self, level, unit, strike, cappedDrop, allowPhase);
            if (clearDrop < 2.0) continue;

            Vec3d aim = clampAim(eye, visualBox);
            if (best == null || clearDrop > best.clearDrop() + 0.25) {
                best = new StrikeTarget(strike, aim, clearDrop);
            }
            if (!allowPhase || clearDrop >= Math.min(cappedDrop - 0.5, 24.0)) {
                break;
            }
        }
        return best;
    }

    public static double findClearApexDrop(ClientPlayerEntity self, ClientWorld level, Box unit, Vec3d start, Vec3d strike,
                                           double desiredDrop, boolean allowPhase) {
        return scanVerticalAirColumn(self, level, unit, strike, desiredDrop, allowPhase);
    }

    private static double scanVerticalAirColumn(ClientPlayerEntity self, ClientWorld level, Box unit,
                                                Vec3d strike, double desiredDrop, boolean allowPhase) {
        Box strikeBox = unit.offset(strike);
        if (!chunksAndBorderReady(level, strikeBox)) return 0.0;
        int minX = MathHelper.floor(strikeBox.minX + 1.0e-5);
        int maxX = MathHelper.floor(strikeBox.maxX - 1.0e-5);
        int minZ = MathHelper.floor(strikeBox.minZ + 1.0e-5);
        int maxZ = MathHelper.floor(strikeBox.maxZ - 1.0e-5);
        BlockPos.Mutable mpos = new BlockPos.Mutable();

        if (!allowPhase) {
            int startY = MathHelper.floor(strikeBox.maxY);
            int limitY = Math.min(level.getTopYInclusive() + 64, MathHelper.ceil(strikeBox.maxY + desiredDrop));
            int highestClearHeadY = startY;
            outer:
            for (int y = startY; y <= limitY; y++) {
                if (y > level.getTopYInclusive()) {
                    highestClearHeadY = y;
                    continue;
                }
                for (int x = minX; x <= maxX; x++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        mpos.set(x, y, z);
                        BlockState bs = level.getBlockState(mpos);
                        if (!bs.isAir() && !bs.getCollisionShape(level, mpos).isEmpty()) {
                            break outer;
                        }
                    }
                }
                highestClearHeadY = y;
            }
            double maxDrop = Math.min(desiredDrop, Math.max(0.0, highestClearHeadY - strikeBox.maxY));
            return maxDrop < 2.0 ? 0.0 : Math.floor(maxDrop);
        }

        double lastReachableFootY = strike.y;
        int startFootY = MathHelper.floor(strike.y) + 1;
        int limitFootY = Math.min(level.getTopYInclusive() + 64, MathHelper.ceil(strike.y + desiredDrop));
        for (int fy = startFootY; fy <= limitFootY; fy++) {
            double candFootY = fy + 0.05;
            if (candFootY - lastReachableFootY > 9.75) {
                break;
            }
            if (fy > level.getTopYInclusive()) {
                lastReachableFootY = candFootY;
                continue;
            }
            if (!isLayerAirFast(level, mpos, minX, maxX, minZ, maxZ, fy)
                    || !isLayerAirFast(level, mpos, minX, maxX, minZ, maxZ, fy + 1)) {
                if (!level.isBlockSpaceEmpty(self, unit.offset(strike.x, candFootY, strike.z))) {
                    continue;
                }
            }
            lastReachableFootY = candFootY;
        }
        double maxDrop = Math.min(desiredDrop, Math.max(0.0, lastReachableFootY - strike.y));
        return maxDrop < 2.0 ? 0.0 : Math.floor(maxDrop);
    }

    private static boolean isLayerAirFast(ClientWorld level, BlockPos.Mutable mpos,
                                          int minX, int maxX, int minZ, int maxZ, int y) {
        if (y > level.getTopYInclusive()) return true;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                mpos.set(x, y, z);
                if (!level.getBlockState(mpos).isAir()) return false;
            }
        }
        return true;
    }

    public static boolean canMoveCleanly(ClientPlayerEntity self, ClientWorld level, Box unit, Vec3d from, Vec3d to) {
        Vec3d delta = to.subtract(from);
        Box startBox = unit.offset(from);
        Box endBox = unit.offset(to);
        Box swept = startBox.stretch(delta);
        if (!chunksAndBorderReady(level, swept)) return false;
        if (!level.isBlockSpaceEmpty(self, swept)) {
            if (!level.isBlockSpaceEmpty(self, endBox)) return false;
            Vec3d collided = Entity.adjustMovementForCollisions(self, delta, startBox, level, List.of());
            return collided.subtract(delta).lengthSquared() < 1.0e-5;
        }
        return true;
    }

    public static boolean boxClear(ClientPlayerEntity self, ClientWorld level, Box box) {
        return chunksAndBorderReady(level, box) && level.isBlockSpaceEmpty(self, box);
    }

    static boolean chunksAndBorderReady(ClientWorld level, Box box) {
        if (!level.getWorldBorder().contains(box)) return false;
        int minCX = ChunkSectionPos.getSectionCoord(MathHelper.floor(box.minX));
        int maxCX = ChunkSectionPos.getSectionCoord(MathHelper.floor(box.maxX));
        int minCZ = ChunkSectionPos.getSectionCoord(MathHelper.floor(box.minZ));
        int maxCZ = ChunkSectionPos.getSectionCoord(MathHelper.floor(box.maxZ));
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                if (!level.isChunkLoaded(cx, cz)) return false;
            }
        }
        return true;
    }

    public static Vec3d clampAim(Vec3d eye, Box box) {
        if (box.contains(eye)) return box.getCenter();
        double ix = Math.min(0.06, box.getLengthX() * 0.25);
        double iy = Math.min(0.06, box.getLengthY() * 0.25);
        double iz = Math.min(0.06, box.getLengthZ() * 0.25);
        return new Vec3d(
                MathHelper.clamp(eye.x, box.minX + ix, box.maxX - ix),
                MathHelper.clamp(eye.y, box.minY + iy, box.maxY - iy),
                MathHelper.clamp(eye.z, box.minZ + iz, box.maxZ - iz));
    }

    public static float[] calcAngles(Vec3d from, Vec3d to, float baseYaw, float lastPitch) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        float rawYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float yaw = baseYaw + MathHelper.wrapDegrees(rawYaw - baseYaw);
        float pitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))), -90.0f, 90.0f);
        if (yaw == baseYaw && pitch == lastPitch) {
            yaw += 1.0e-3f;
        }
        return new float[]{yaw, pitch};
    }

    public static Vec3d stepFlight(ClientPlayerEntity self, Vec3d from, Vec3d goal, double maxStep) {
        ClientWorld level = (ClientWorld) self.getEntityWorld();
        Box unit = self.getDimensions(EntityPose.STANDING).getBoxAt(Vec3d.ZERO).expand(0.08);
        Vec3d diff = goal.subtract(from);
        double len = diff.length();
        if (len < 1.0e-5) return Vec3d.ZERO;

        Vec3d direct = len > maxStep ? diff.multiply(maxStep / len) : diff;
        if (canMoveCleanly(self, level, unit, from, from.add(direct))) return direct;

        if (diff.y > 0.2) {
            Vec3d up = new Vec3d(0.0, Math.min(maxStep, diff.y + 1.5), 0.0);
            if (canMoveCleanly(self, level, unit, from, from.add(up))) return up;
        }

        Vec3d horiz = new Vec3d(diff.x, 0.0, diff.z);
        if (horiz.lengthSquared() > 1.0e-4) {
            double hLen = horiz.length();
            Vec3d hStep = hLen > maxStep ? horiz.multiply(maxStep / hLen) : horiz;
            if (canMoveCleanly(self, level, unit, from, from.add(hStep))) return hStep;
            Vec3d dir = horiz.normalize();
            double[] degs = {45.0, -45.0, 90.0, -90.0};
            for (double deg : degs) {
                double rad = Math.toRadians(deg);
                Vec3d rot = new Vec3d(dir.x * Math.cos(rad) - dir.z * Math.sin(rad), 0.0,
                        dir.x * Math.sin(rad) + dir.z * Math.cos(rad)).multiply(Math.min(maxStep, Math.max(2.0, hLen)));
                if (canMoveCleanly(self, level, unit, from, from.add(rot))) return rot;
            }
        }

        Vec3d half = direct.multiply(0.5);
        return canMoveCleanly(self, level, unit, from, from.add(half)) ? half : Vec3d.ZERO;
    }
}
