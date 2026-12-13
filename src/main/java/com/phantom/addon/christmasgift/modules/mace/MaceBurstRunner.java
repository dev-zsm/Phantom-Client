package com.phantom.addon.christmasgift.modules.mace;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MaceItem;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.phantom.addon.christmasgift.compat.McCompat;
import com.phantom.mixin.christmasgift.EntityRotationAccessor;
import com.phantom.mixin.christmasgift.MultiPlayerGameModeInvoker;

import java.util.ArrayList;
import java.util.List;

/**
 * Plans and executes single-hit or double-tap packetized mace smash bursts.
 */
public final class MaceBurstRunner {
    public record HitPass(List<Vec3d> preSteps, Vec3d strikePos, float yaw, float pitch, double dropHeight) {}
    public record SequencePlan(List<HitPass> hits, List<Vec3d> postStrikeSteps, Vec3d finalPos,
                               float lastSentYaw, float lastSentPitch, int totalMovePackets,
                               double primaryFall, boolean returnsHome) {}

    private MaceBurstRunner() {}

    public static int findBestMaceHotbar(ClientPlayerEntity player, boolean autoSwap) {
        if (!autoSwap) {
            int sel = player.getInventory().getSelectedSlot();
            return player.getInventory().getStack(sel).getItem() instanceof MaceItem ? sel : -1;
        }
        int bestSlot = -1;
        float bestScore = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (!(stack.getItem() instanceof MaceItem)) continue;
            float score = 10.0f + getDensityLevel(stack) * 40.0f;
            ItemEnchantmentsComponent ench = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
            for (var entry : ench.getEnchantmentEntries()) {
                int lvl = entry.getIntValue();
                if (entry.getKey().matchesKey(Enchantments.BREACH)) score += lvl * 18.0f;
                else if (entry.getKey().matchesKey(Enchantments.SHARPNESS)) score += lvl * 2.0f;
            }
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    static int getDensityLevel(ItemStack stack) {
        ItemEnchantmentsComponent ench = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        for (var entry : ench.getEnchantmentEntries()) {
            if (entry.getKey().matchesKey(Enchantments.DENSITY)) return entry.getIntValue();
        }
        return 0;
    }

    static double computeRawMaceDamage(ItemStack mace, double drop, boolean crit, float strengthScale) {
        if (drop <= 1.5) return 6.0 * (0.2 + 0.8 * strengthScale * strengthScale);
        double base = 6.0 * (0.2 + 0.8 * strengthScale * strengthScale);
        double bonus;
        if (drop <= 3.0) bonus = 4.0 * drop;
        else if (drop <= 8.0) bonus = 12.0 + 2.0 * (drop - 3.0);
        else bonus = 22.0 + (drop - 8.0);
        double density = 0.5 * getDensityLevel(mace) * drop;
        double total = base + bonus + density;
        if (crit) total *= 1.5;
        return total;
    }

    public static SequencePlan buildVerticalOrFullPlan(ClientPlayerEntity player, MaceHeightPlanner.StrikeTarget targetPlan,
                                                       ItemStack maceStack, boolean doubleTap,
                                                       boolean wantReturn, boolean allowPhase, boolean capNetherRoof,
                                                       double desiredHeight, int maxBurstPackets) {
        ClientWorld level = (ClientWorld) player.getEntityWorld();
        Box unit = player.getDimensions(EntityPose.STANDING).getBoxAt(Vec3d.ZERO);
        Vec3d start = player.getEntityPos();
        Vec3d strike = targetPlan.strikePos();
        boolean blockRoof = capNetherRoof && level.getDimension().hasCeiling() && start.y < 127.5;
        boolean horizMoved = start.squaredDistanceTo(strike) > 0.04;
        boolean doReturn = wantReturn && horizMoved;

        List<Vec3d> returnPath = doReturn
                ? MacePathfinder.findPacketPath(player, strike, start, Math.max(1, maxBurstPackets - 6), allowPhase, !blockRoof)
                : List.of();
        boolean returning = doReturn && returnPath != null && !returnPath.isEmpty()
                && returnPath.size() + 6 <= maxBurstPackets;
        List<Vec3d> postSteps = returning ? returnPath : List.of();

        int remainingBudget = maxBurstPackets - postSteps.size();
        if (remainingBudget < 2) return null;

        float baseYaw = com.phantom.Phantom.ROTATION_MANAGER.isRotating() ? com.phantom.Phantom.ROTATION_MANAGER.getServerYaw() : player.getYaw();
        float basePitch = com.phantom.Phantom.ROTATION_MANAGER.isRotating() ? com.phantom.Phantom.ROTATION_MANAGER.getServerPitch() : player.getPitch();
        Vec3d eye = new Vec3d(strike.x, strike.y + player.getEyeHeight(EntityPose.STANDING), strike.z);
        float[] angles1 = MaceHeightPlanner.calcAngles(eye, targetPlan.aimPoint(), baseYaw, basePitch);
        float yaw2 = angles1[0] + 0.0025f;
        float pitch2 = angles1[1];

        if (doubleTap && remainingBudget >= 8) {
            SequencePlan twoHit = tryBuildDoubleTap(player, level, unit, start, strike, postSteps,
                    returning, allowPhase, !blockRoof, maceStack, targetPlan.clearDrop(), desiredHeight, remainingBudget,
                    angles1[0], angles1[1], yaw2, pitch2);
            if (twoHit != null) return twoHit;
        }

        int singleTop = (int) Math.floor(Math.min(desiredHeight, targetPlan.clearDrop()));
        int[] candidateDrops = {singleTop, Math.min(singleTop, 65), Math.min(singleTop, 45), Math.min(singleTop, 28),
                Math.min(singleTop, 16), Math.min(singleTop, 11), Math.min(singleTop, 7), Math.min(singleTop, 4)};
        int lastTried = -1;
        for (int drop : candidateDrops) {
            if (drop < 2 || drop == lastTried) continue;
            lastTried = drop;
            Vec3d apex = new Vec3d(strike.x, strike.y + drop, strike.z);
            int downMax = Math.max(1, remainingBudget - 1);
            List<Vec3d> down = MacePathfinder.subdivideClean(player, level, unit, apex, strike, downMax, allowPhase);
            if (down == null || down.isEmpty()) continue;
            int upMax = remainingBudget - down.size();
            if (upMax < 1) continue;
            List<Vec3d> toApex = MacePathfinder.findPacketPath(player, start, apex, upMax, allowPhase, !blockRoof);
            if (toApex == null) continue;

            List<Vec3d> pre1 = new ArrayList<>(toApex.size() + down.size() - 1);
            pre1.addAll(toApex);
            for (int i = 0; i < down.size() - 1; i++) pre1.add(down.get(i));

            int total = pre1.size() + 1 + postSteps.size();
            if (total > maxBurstPackets) continue;

            HitPass hit1 = new HitPass(pre1, strike, angles1[0], angles1[1], drop);
            return new SequencePlan(List.of(hit1), postSteps, returning ? start : strike,
                    angles1[0], angles1[1], total, drop, returning);
        }
        return null;
    }

    private static SequencePlan tryBuildDoubleTap(ClientPlayerEntity player, ClientWorld level, Box unit,
                                                  Vec3d start, Vec3d strike, List<Vec3d> postSteps,
                                                  boolean returning, boolean allowPhase, boolean allowRoofBridge,
                                                  ItemStack maceStack, double clearDrop, double desiredHeight,
                                                  int remainingBudget, float yaw1, float pitch1, float yaw2, float pitch2) {
        double priorFall = MaceFlightController.currentServerFallDistance();

        double[] h1Candidates = {0.0, 11.5, 14.5, 18.5, 24.0, 32.0, 42.0};
        for (double targetH1 : h1Candidates) {
            double h1 = Math.min(clearDrop, targetH1);
            if (targetH1 > 0.0 && h1 < 6.0) continue;

            List<Vec3d> pre1;
            int hit1Packets;
            if (h1 <= 0.05) {
                List<Vec3d> toStrike = MacePathfinder.findPacketPath(player, start, strike, Math.max(1, remainingBudget - 4), allowPhase, allowRoofBridge);
                if (toStrike == null || toStrike.isEmpty()) break;
                pre1 = new ArrayList<>(Math.max(0, toStrike.size() - 1));
                for (int i = 0; i < toStrike.size() - 1; i++) pre1.add(toStrike.get(i));
                hit1Packets = toStrike.size();
            } else {
                int s1 = Math.max(1, (int) Math.ceil(h1 / 9.5) + (allowPhase ? 1 : 0));
                if (s1 > Math.min(6, remainingBudget / 2 - 2)) continue;
                Vec3d apex1 = new Vec3d(strike.x, strike.y + h1, strike.z);
                List<Vec3d> down1 = MacePathfinder.subdivideClean(player, level, unit, apex1, strike, s1, allowPhase);
                if (down1 == null || down1.isEmpty()) continue;
                List<Vec3d> toApex1 = MacePathfinder.findPacketPath(player, start, apex1, Math.max(1, remainingBudget - down1.size() - 4), allowPhase, allowRoofBridge);
                if (toApex1 == null) break;
                pre1 = new ArrayList<>(toApex1.size() + down1.size() - 1);
                pre1.addAll(toApex1);
                for (int i = 0; i < down1.size() - 1; i++) pre1.add(down1.get(i));
                hit1Packets = pre1.size() + 1;
            }

            double actualFall1 = priorFall + downwardDistance(start, pre1, strike);
            double dmg1 = computeRawMaceDamage(maceStack, actualFall1, false, 0.0f);
            if (dmg1 < 78.0) continue;

            int leftForHit2 = remainingBudget - hit1Packets;
            int maxS2 = leftForHit2 / 2;
            if (maxS2 < 2) continue;

            double minNeededH2 = actualFall1 + 14.0;
            double goalH2 = Math.max(desiredHeight, minNeededH2);
            int topS2 = Math.min(maxS2, Math.max(2, (int) Math.ceil(Math.min(clearDrop, Math.max(goalH2, maxS2 * 9.5)) / 9.5) + (allowPhase ? 1 : 0)));

            for (int s2 = topS2; s2 >= 2; s2--) {
                double h2 = Math.min(clearDrop, (allowPhase ? Math.max(1, s2 - 1) : s2) * 9.5);
                if (h2 <= actualFall1 + 4.0) continue;
                double dmg2 = computeRawMaceDamage(maceStack, h2, false, 0.0f);
                if (dmg2 - dmg1 < 42.0) continue;

                Vec3d apex2 = new Vec3d(strike.x, strike.y + h2, strike.z);
                List<Vec3d> up2 = MacePathfinder.subdivideClean(player, level, unit, strike, apex2, s2, allowPhase);
                List<Vec3d> down2 = up2 == null ? null : MacePathfinder.subdivideClean(player, level, unit, apex2, strike, s2, allowPhase);
                if (up2 == null || down2 == null || down2.isEmpty()) continue;

                List<Vec3d> pre2 = new ArrayList<>(up2.size() + down2.size() - 1);
                pre2.addAll(up2);
                for (int i = 0; i < down2.size() - 1; i++) pre2.add(down2.get(i));

                int total = hit1Packets + pre2.size() + 1 + postSteps.size();
                if (total > postSteps.size() + remainingBudget) continue;

                HitPass pass1 = new HitPass(pre1, strike, yaw1, pitch1, actualFall1);
                HitPass pass2 = new HitPass(pre2, strike, yaw2, pitch2, h2);
                return new SequencePlan(List.of(pass1, pass2), postSteps, returning ? start : strike,
                        yaw2, pitch2, total, h2, returning);
            }
        }
        return null;
    }

    private static double downwardDistance(Vec3d start, List<Vec3d> preSteps, Vec3d end) {
        double down = 0.0;
        double prevY = start.y;
        for (Vec3d p : preSteps) {
            if (p.y < prevY) down -= (double) ((float) (p.y - prevY));
            prevY = p.y;
        }
        if (end.y < prevY) down -= (double) ((float) (end.y - prevY));
        return down;
    }

    public static SequencePlan buildHorizontalOnlyPlan(ClientPlayerEntity player, MaceHeightPlanner.StrikeTarget targetPlan,
                                                       boolean wantReturn, boolean allowPhase,
                                                       double accumulatedFall, int maxBurstPackets) {
        Vec3d start = player.getEntityPos();
        Vec3d strike = targetPlan.strikePos();
        if (strike.y >= start.y - 0.1) return null;

        List<Vec3d> toStrike = MacePathfinder.findPacketPath(player, start, strike, maxBurstPackets, allowPhase);
        if (toStrike == null || toStrike.isEmpty()) return null;
        for (int i = 0; i < toStrike.size(); i++) {
            double prevY = i == 0 ? start.y : toStrike.get(i - 1).y;
            if (toStrike.get(i).y > prevY + 1.0e-4) return null;
        }

        List<Vec3d> returnPath = wantReturn
                ? MacePathfinder.findPacketPath(player, strike, start, Math.max(1, maxBurstPackets - toStrike.size()), allowPhase)
                : null;
        boolean returning = returnPath != null && !returnPath.isEmpty()
                && toStrike.size() + returnPath.size() <= maxBurstPackets;
        List<Vec3d> postSteps = returning ? returnPath : List.of();

        List<Vec3d> pre1 = new ArrayList<>(Math.max(0, toStrike.size() - 1));
        for (int i = 0; i < toStrike.size() - 1; i++) pre1.add(toStrike.get(i));

        float baseYaw = com.phantom.Phantom.ROTATION_MANAGER.isRotating() ? com.phantom.Phantom.ROTATION_MANAGER.getServerYaw() : player.getYaw();
        float basePitch = com.phantom.Phantom.ROTATION_MANAGER.isRotating() ? com.phantom.Phantom.ROTATION_MANAGER.getServerPitch() : player.getPitch();
        Vec3d eye = new Vec3d(strike.x, strike.y + player.getEyeHeight(EntityPose.STANDING), strike.z);
        float[] angles = MaceHeightPlanner.calcAngles(eye, targetPlan.aimPoint(), baseYaw, basePitch);

        int total = toStrike.size() + postSteps.size();
        HitPass pass1 = new HitPass(pre1, strike, angles[0], angles[1], accumulatedFall + (start.y - strike.y));
        return new SequencePlan(List.of(pass1), postSteps, returning ? start : strike,
                angles[0], angles[1], total, accumulatedFall + (start.y - strike.y), returning);
    }

    public static void runSequence(ClientPlayerEntity player, Entity target, SequencePlan seq,
                                   int maceSlot, boolean silentSwap) {
        int prevSlot = MaceFlightController.currentServerSlot();
        boolean changedSlot = maceSlot >= 0 && maceSlot != prevSlot;
        boolean wasSprinting = player.isSprinting();

        if (changedSlot) {
            if (!silentSwap) selectHotbar(player, maceSlot);
            MaceFlightController.sendBurstPacket(new UpdateSelectedSlotC2SPacket(maceSlot));
        }
        if (wasSprinting) {
            MaceFlightController.sendBurstPacket(new ClientCommandC2SPacket(
                    player, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
            player.setSprinting(false);
        }
        if (seq.hits().size() >= 2) {
            MaceFlightController.sendBurstPacket(McCompat.createSwingPacket(Hand.MAIN_HAND));
        }

        for (HitPass pass : seq.hits()) {
            for (Vec3d p : pass.preSteps()) {
                MaceFlightController.sendBurstPacket(new PlayerMoveC2SPacket.PositionAndOnGround(p.x, p.y, p.z, false, false));
            }
            MaceFlightController.sendBurstPacket(new PlayerMoveC2SPacket.Full(
                    pass.strikePos().x, pass.strikePos().y, pass.strikePos().z,
                    pass.yaw(), pass.pitch(), false, false));
            MaceFlightController.sendBurstPacket(McCompat.createAttackPacket(target, false));
            MaceFlightController.onMaceSmashResetFall();
            MaceFlightController.sendBurstPacket(McCompat.createSwingPacket(Hand.MAIN_HAND));
        }
        McCompat.swingHand(player, Hand.MAIN_HAND, false);
        player.resetTicksSince();

        if (seq.returnsHome()) {
            for (Vec3d p : seq.postStrikeSteps()) {
                MaceFlightController.sendBurstPacket(new PlayerMoveC2SPacket.PositionAndOnGround(p.x, p.y, p.z, false, false));
            }
        } else {
            player.setPosition(seq.finalPos().x, seq.finalPos().y, seq.finalPos().z);
        }

        if (changedSlot && silentSwap && prevSlot >= 0 && prevSlot <= 8) {
            MaceFlightController.sendBurstPacket(new UpdateSelectedSlotC2SPacket(prevSlot));
        }

        player.onLanding();
        player.setVelocity(Vec3d.ZERO);
        syncClientPacketCache(player, seq.finalPos());
        MaceFlightController.suppressNativeMovementThisTick();
    }

    public static void runDirectHit(ClientPlayerEntity player, LivingEntity target, int maceSlot, boolean silentSwap) {
        int prevSlot = MaceFlightController.currentServerSlot();
        boolean changedSlot = maceSlot >= 0 && maceSlot != prevSlot;
        if (changedSlot) {
            if (!silentSwap) selectHotbar(player, maceSlot);
            MaceFlightController.sendBurstPacket(new UpdateSelectedSlotC2SPacket(maceSlot));
        }
        if (player.isSprinting()) {
            MaceFlightController.sendBurstPacket(new ClientCommandC2SPacket(
                    player, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
            player.setSprinting(false);
        }

        Vec3d eye = player.getEyePos();
        Vec3d aim = MaceHeightPlanner.clampAim(eye, target.getBoundingBox());
        float baseYaw = com.phantom.Phantom.ROTATION_MANAGER.isRotating() ? com.phantom.Phantom.ROTATION_MANAGER.getServerYaw() : player.getYaw();
        float basePitch = com.phantom.Phantom.ROTATION_MANAGER.isRotating() ? com.phantom.Phantom.ROTATION_MANAGER.getServerPitch() : player.getPitch();
        float[] angles = MaceHeightPlanner.calcAngles(eye, aim, baseYaw, basePitch);

        MaceFlightController.sendBurstPacket(new PlayerMoveC2SPacket.Full(
                player.getX(), player.getY(), player.getZ(), angles[0], angles[1], false, false));
        MaceFlightController.sendBurstPacket(McCompat.createAttackPacket(target, false));
        MaceFlightController.onMaceSmashResetFall();
        MaceFlightController.sendBurstPacket(McCompat.createSwingPacket(Hand.MAIN_HAND));
        McCompat.swingHand(player, Hand.MAIN_HAND, false);
        player.resetTicksSince();

        if (changedSlot && silentSwap && prevSlot >= 0 && prevSlot <= 8) {
            MaceFlightController.sendBurstPacket(new UpdateSelectedSlotC2SPacket(prevSlot));
        }
        player.onLanding();
        syncClientPacketCache(player, player.getEntityPos());
        MaceFlightController.suppressNativeMovementThisTick();
    }

    private static void selectHotbar(ClientPlayerEntity player, int slot) {
        if (slot < 0 || slot > 8) return;
        player.getInventory().setSelectedSlot(slot);
        var gm = MinecraftClient.getInstance().interactionManager;
        if (gm != null) ((MultiPlayerGameModeInvoker) gm).christmasgift$ensureHasSentCarriedItem();
    }

    private static void syncClientPacketCache(ClientPlayerEntity player, Vec3d pos) {
        EntityRotationAccessor acc = (EntityRotationAccessor) player;
        acc.tridentfly$setXLast(pos.x);
        acc.tridentfly$setYLast(pos.y);
        acc.tridentfly$setZLast(pos.z);
        acc.tridentfly$setYRotLast(player.getYaw());
        acc.tridentfly$setXRotLast(player.getPitch());
        acc.tridentfly$setLastOnGround(false);
        acc.tridentfly$setPositionReminder(0);
    }
}
