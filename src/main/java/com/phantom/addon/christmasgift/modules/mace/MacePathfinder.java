package com.phantom.addon.christmasgift.modules.mace;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.EntityPose;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Finds collision-free multi-packet teleport paths within vanilla movement step limits.
 */
public final class MacePathfinder {
    public static final double MAX_PACKET_STEP = 9.75;
    private static final int GRID = 5;
    private static final int MAX_ASTAR_EXPANSIONS = 96;
    private static final int[][] NEIGHBORS = buildNeighbors();

    private MacePathfinder() {}

    private static int[][] buildNeighbors() {
        List<int[]> list = new ArrayList<>();
        int[][] raw = {
                {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1},
                {0, 1, 0}, {0, -1, 0},
                {1, 0, 1}, {1, 0, -1}, {-1, 0, 1}, {-1, 0, -1},
                {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}
        };
        for (int[] r : raw) {
            list.add(new int[]{r[0] * GRID, r[1] * GRID, r[2] * GRID});
        }
        return list.toArray(new int[0][]);
    }

    public static List<Vec3d> findPacketPath(ClientPlayerEntity player, Vec3d from, Vec3d to, int maxPackets) {
        return findPacketPath(player, from, to, maxPackets, false);
    }

    public static List<Vec3d> findPacketPath(ClientPlayerEntity player, Vec3d from, Vec3d to, int maxPackets, boolean allowPhase) {
        return findPacketPath(player, from, to, maxPackets, allowPhase, true);
    }

    public static List<Vec3d> findPacketPath(ClientPlayerEntity player, Vec3d from, Vec3d to, int maxPackets,
                                            boolean allowPhase, boolean allowRoofBridge) {
        ClientWorld level = (ClientWorld) player.getEntityWorld();
        Box unit = player.getDimensions(EntityPose.STANDING).getBoxAt(Vec3d.ZERO);
        if (from.squaredDistanceTo(to) < 1.0e-4) return List.of();
        double maxAllowedY = (!allowRoofBridge && level.getDimension().hasCeiling() && from.y < 127.5)
                ? 125.15 : Double.POSITIVE_INFINITY;

        List<Vec3d> direct = subdivideClean(player, level, unit, from, to, maxPackets, allowPhase);
        if (direct != null) return direct;

        if (allowPhase && allowRoofBridge) {
            double minY = Math.min(from.y, to.y);
            if (minY >= 110.0 && minY <= 127.8) {
                List<Vec3d> roof = trySkyBridge(player, level, unit, from, to, 128.1, maxPackets, true);
                if (roof != null) return roof;
            }
        }

        double highY = Math.max(from.y, to.y);
        for (int lift : new int[]{3, 6, 9, 13, 22, 36, 52}) {
            if (highY + lift > maxAllowedY) break;
            List<Vec3d> over = trySkyBridge(player, level, unit, from, to, highY + lift, maxPackets, allowPhase);
            if (over != null) return over;
        }

        double[][] escapeDirs = {
                {1, 0}, {-1, 0}, {0, 1}, {0, -1},
                {0.7071, 0.7071}, {0.7071, -0.7071}, {-0.7071, 0.7071}, {-0.7071, -0.7071}
        };
        for (double dist : new double[]{3.0, 6.0, 9.0}) {
            for (double[] d : escapeDirs) {
                Vec3d esc = new Vec3d(from.x + d[0] * dist, from.y, from.z + d[1] * dist);
                if (!MaceHeightPlanner.canMoveCleanly(player, level, unit, from, esc)) continue;
                List<Vec3d> rem = subdivideClean(player, level, unit, esc, to, maxPackets - 1, allowPhase);
                if (rem != null) {
                    List<Vec3d> out = new ArrayList<>(1 + rem.size());
                    out.add(esc);
                    out.addAll(rem);
                    return out;
                }
                for (int lift : new int[]{9, 14, 24}) {
                    if (highY + lift > maxAllowedY) break;
                    List<Vec3d> over = trySkyBridge(player, level, unit, esc, to, highY + lift, maxPackets - 1, allowPhase);
                    if (over != null) {
                        List<Vec3d> out = new ArrayList<>(1 + over.size());
                        out.add(esc);
                        out.addAll(over);
                        return out;
                    }
                }
            }
        }

        List<Vec3d> waypoints = runCoarseAStar(player, level, unit, from, to, maxPackets * MAX_PACKET_STEP * 1.35);
        if (waypoints == null) return null;
        List<Vec3d> smoothed = smoothToPackets(player, level, unit, from, waypoints, maxPackets);
        return smoothed != null ? smoothed : subdivideWaypoints(player, level, unit, from, waypoints, maxPackets);
    }

    private static List<Vec3d> trySkyBridge(ClientPlayerEntity player, ClientWorld level, Box unit,
                                           Vec3d from, Vec3d to, double bridgeY, int maxPackets, boolean allowPhase) {
        if (maxPackets < 2) return null;
        Vec3d midA = new Vec3d(from.x, bridgeY, from.z);
        Vec3d midB = new Vec3d(to.x, bridgeY, to.z);
        List<Vec3d> p1 = subdivideClean(player, level, unit, from, midA, maxPackets, allowPhase);
        if (p1 == null) return null;
        List<Vec3d> p2 = subdivideClean(player, level, unit, midA, midB, maxPackets - p1.size(), false);
        if (p2 == null) return null;
        List<Vec3d> p3 = subdivideClean(player, level, unit, midB, to, maxPackets - p1.size() - p2.size(), allowPhase);
        if (p3 == null) return null;
        List<Vec3d> combined = new ArrayList<>(p1.size() + p2.size() + p3.size());
        combined.addAll(p1);
        combined.addAll(p2);
        combined.addAll(p3);
        if (!allowPhase) {
            List<Vec3d> smoothed = smoothToPackets(player, level, unit, from, combined, maxPackets);
            if (smoothed != null) return smoothed;
        }
        return combined;
    }

    private static List<Vec3d> subdivideWaypoints(ClientPlayerEntity player, ClientWorld level, Box unit,
                                                 Vec3d origin, List<Vec3d> waypoints, int maxPackets) {
        List<Vec3d> out = new ArrayList<>();
        Vec3d cur = origin;
        for (Vec3d wp : waypoints) {
            List<Vec3d> seg = subdivideClean(player, level, unit, cur, wp, maxPackets - out.size());
            if (seg == null) return null;
            out.addAll(seg);
            cur = wp;
        }
        return out;
    }

    public static List<Vec3d> subdivideClean(ClientPlayerEntity player, ClientWorld level, Box unit, Vec3d from, Vec3d to, int maxPackets) {
        return subdivideClean(player, level, unit, from, to, maxPackets, false);
    }

    public static List<Vec3d> subdivideClean(ClientPlayerEntity player, ClientWorld level, Box unit, Vec3d from, Vec3d to,
                                            int maxPackets, boolean allowPhase) {
        if (allowPhase && from.x == to.x && from.z == to.z) {
            return subdivideVerticalPhase(player, level, unit, from.x, from.y, to.y, from.z, maxPackets);
        }
        Vec3d diff = to.subtract(from);
        double dist = diff.length();
        if (dist < 1.0e-4) return List.of();
        int steps = Math.max(1, (int) Math.ceil(dist / MAX_PACKET_STEP));
        if (steps > maxPackets) return null;
        List<Vec3d> out = new ArrayList<>(steps);
        Vec3d prev = from;
        for (int i = 1; i <= steps; i++) {
            Vec3d next = i == steps ? to : from.add(diff.multiply((double) i / steps));
            if (!MaceHeightPlanner.canMoveCleanly(player, level, unit, prev, next)) return null;
            out.add(next);
            prev = next;
        }
        return out;
    }

    private static List<Vec3d> subdivideVerticalPhase(ClientPlayerEntity player, ClientWorld level, Box unit,
                                                     double x, double fromY, double toY, double z, int maxPackets) {
        if (Math.abs(toY - fromY) < 1.0e-4) return List.of();
        if (!MaceHeightPlanner.boxClear(player, level, unit.offset(x, toY, z))) return null;
        List<Vec3d> out = new ArrayList<>();
        double curY = fromY;
        double dir = toY > fromY ? 1.0 : -1.0;
        while (Math.abs(toY - curY) > 1.0e-4) {
            if (out.size() >= maxPackets) return null;
            if (Math.abs(toY - curY) <= MAX_PACKET_STEP) {
                out.add(new Vec3d(x, toY, z));
                return out;
            }
            double bestY = Double.NaN;
            double maxReach = curY + dir * MAX_PACKET_STEP;
            if (MaceHeightPlanner.boxClear(player, level, unit.offset(x, maxReach, z))) {
                bestY = maxReach;
            } else {
                for (double back = 0.35; back <= MAX_PACKET_STEP - 0.35; back += 0.35) {
                    double cand = maxReach - dir * back;
                    if (MaceHeightPlanner.boxClear(player, level, unit.offset(x, cand, z))) {
                        bestY = cand;
                        break;
                    }
                    double snapped = MathHelper.floor(cand) + 0.05;
                    if ((dir > 0 ? (snapped > curY + 0.25 && snapped <= maxReach) : (snapped < curY - 0.25 && snapped >= maxReach))
                            && MaceHeightPlanner.boxClear(player, level, unit.offset(x, snapped, z))) {
                        bestY = snapped;
                        break;
                    }
                }
            }
            if (Double.isNaN(bestY)) return null;
            out.add(new Vec3d(x, bestY, z));
            curY = bestY;
        }
        return out;
    }

    private static List<Vec3d> smoothToPackets(ClientPlayerEntity player, ClientWorld level, Box unit,
                                              Vec3d origin, List<Vec3d> waypoints, int maxPackets) {
        if (waypoints.isEmpty()) return List.of();
        List<Vec3d> anchors = new ArrayList<>(waypoints.size() + 1);
        anchors.add(origin);
        anchors.addAll(waypoints);

        List<Vec3d> out = new ArrayList<>();
        int idx = 0;
        while (idx < anchors.size() - 1) {
            int bestNext = idx + 1;
            List<Vec3d> bestSeg = null;
            for (int j = anchors.size() - 1; j > idx; j--) {
                List<Vec3d> seg = subdivideClean(player, level, unit, anchors.get(idx), anchors.get(j), maxPackets - out.size());
                if (seg != null) {
                    bestNext = j;
                    bestSeg = seg;
                    break;
                }
            }
            if (bestSeg == null) return null;
            out.addAll(bestSeg);
            if (out.size() > maxPackets) return null;
            idx = bestNext;
        }
        return out;
    }

    private static List<Vec3d> runCoarseAStar(ClientPlayerEntity player, ClientWorld level, Box unit,
                                             Vec3d start, Vec3d goal, double maxTravel) {
        int sx = snap(start.x), sy = snap(start.y), sz = snap(start.z);
        int gx = snap(goal.x), gy = snap(goal.y), gz = snap(goal.z);

        Vec3d startNodeVec = nodeVec(sx, sy, sz);
        if (!MaceHeightPlanner.canMoveCleanly(player, level, unit, start, startNodeVec)) {
            startNodeVec = start;
        }

        long startKey = pack(sx, sy, sz);
        Long2DoubleOpenHashMap gScore = new Long2DoubleOpenHashMap();
        gScore.defaultReturnValue(Double.POSITIVE_INFINITY);
        Long2LongOpenHashMap parent = new Long2LongOpenHashMap();
        LongOpenHashSet closed = new LongOpenHashSet();

        record Node(long key, int x, int y, int z, double f) {}
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::f));

        gScore.put(startKey, 0.0);
        open.add(new Node(startKey, sx, sy, sz, Math.hypot(gx - sx, Math.hypot(gy - sy, gz - sz))));

        int expansions = 0;
        while (!open.isEmpty() && expansions++ < MAX_ASTAR_EXPANSIONS) {
            Node cur = open.poll();
            if (!closed.add(cur.key)) continue;

            Vec3d curPos = cur.key == startKey ? startNodeVec : nodeVec(cur.x, cur.y, cur.z);
            if (curPos.distanceTo(goal) <= MAX_PACKET_STEP * 1.5
                    && MaceHeightPlanner.canMoveCleanly(player, level, unit, curPos, goal)) {
                List<Vec3d> rev = new ArrayList<>();
                rev.add(goal);
                long k = cur.key;
                while (k != startKey) {
                    rev.add(nodeVec(unpackX(k), unpackY(k), unpackZ(k)));
                    k = parent.get(k);
                }
                if (startNodeVec != start) rev.add(startNodeVec);
                Collections.reverse(rev);
                return rev;
            }

            double curG = gScore.get(cur.key);
            if (curG > maxTravel) continue;

            for (int[] off : NEIGHBORS) {
                int nx = cur.x + off[0];
                int ny = cur.y + off[1];
                int nz = cur.z + off[2];
                if (ny < level.getBottomY() + 1 || ny > level.getTopYInclusive() + 64) continue;
                long nKey = pack(nx, ny, nz);
                if (closed.contains(nKey)) continue;

                double stepCost = Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]);
                double tentativeG = curG + stepCost;
                if (tentativeG >= gScore.get(nKey)) continue;

                Vec3d nextPos = nodeVec(nx, ny, nz);
                if (!MaceHeightPlanner.canMoveCleanly(player, level, unit, curPos, nextPos)) continue;

                gScore.put(nKey, tentativeG);
                parent.put(nKey, cur.key);
                double h = goal.distanceTo(nextPos);
                open.add(new Node(nKey, nx, ny, nz, tentativeG + h * 1.15));
            }
        }
        return null;
    }

    private static int snap(double v) {
        return MathHelper.floor(Math.round(v / GRID) * (double) GRID);
    }

    private static Vec3d nodeVec(int x, int y, int z) {
        return new Vec3d(x + 0.5, y + 1.15, z + 0.5);
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) (y & 0xFFF);
    }

    private static int unpackX(long k) {
        int v = (int) (k >> 38);
        return (v & 0x2000000) != 0 ? (v | ~0x3FFFFFF) : v;
    }

    private static int unpackZ(long k) {
        int v = (int) ((k >> 12) & 0x3FFFFFF);
        return (v & 0x2000000) != 0 ? (v | ~0x3FFFFFF) : v;
    }

    private static int unpackY(long k) {
        int v = (int) (k & 0xFFF);
        return (v & 0x800) != 0 ? (v | ~0xFFF) : v;
    }
}
