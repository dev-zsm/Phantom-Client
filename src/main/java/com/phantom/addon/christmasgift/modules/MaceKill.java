package com.phantom.addon.christmasgift.modules;

import com.phantom.addon.christmasgift.util.GameLeftEvent;

import com.phantom.settings.Setting;

import com.phantom.modules.Module;
import com.phantom.event.system.Subscribe;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MaceItem;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.phantom.addon.christmasgift.ChristmasGiftAddon;
import com.phantom.addon.christmasgift.modules.mace.MaceBurstRunner;
import com.phantom.addon.christmasgift.modules.mace.MaceFlightController;
import com.phantom.addon.christmasgift.modules.mace.MaceHeightPlanner;
import com.phantom.addon.christmasgift.modules.mace.MacePathfinder;

import java.util.List;

/**
 * Automated / packet-assisted Mace smash module ported from Arketamine for Meteor Client 26.3.
 */
public class MaceKill extends Module {
    private enum RunPhase { IDLE, CLIMB_NORMAL, DROP_NORMAL }

    private static MaceKill INSTANCE;

    private final Setting<Boolean> horizontal = bool("Horizontal", "Teleports horizontally to the strike column.", true);

    private final Setting<Boolean> vertical = bool("Vertical", "Teleports vertically up and down to stack mace fall distance.", true);

    private final Setting<Boolean> roofPhase = bool("RoofPhase", "Allows phasing vertically through blocks when planning strike drops.", true);

    private final Setting<Boolean> netherRoofCap = bool("NetherRoofCap", "Keeps strike paths below Nether bedrock when started under the roof.", false).setVisibility(v -> roofPhase.getValue());

    private final Setting<Boolean> doubleTap = bool("DoubleTap", "Performs a two-hit mace smash sequence when packet budget allows.", true).setVisibility(v -> vertical.getValue());

    private final Setting<Boolean> grimTimerCap = bool("GrimTimerCap", "Caps burst packet count to Grim timer balance limits.", true);

    private final Setting<Double> maxRange = num("MaxRange", "Maximum target acquisition range.", 36.0, 3.0, 500.0);

    private final Setting<Integer> height = num("Height", "Target drop height in blocks.", 65, 10, 170);

    private final Setting<Boolean> maximum = bool("Maximum", "Maximizes vertical drop height up to 155 blocks.", false);

    private final Setting<Boolean> returnBack = bool("ReturnBack", "Teleports back to your pre-burst position after striking.", true).setVisibility(v -> horizontal.getValue());

    private final Setting<Boolean> autoAttack = bool("AutoAttack", "Automatically acquires targets and triggers bursts.", true);

    private final Setting<Boolean> autoSwap = bool("AutoSwap", "Finds and equips the best mace in your hotbar.", true);

    private final Setting<Boolean> silentSwap = bool("SilentSwap", "Restores the previous server hotbar slot after striking.", true).setVisibility(v -> autoSwap.getValue());

    private final Setting<Boolean> mobs = bool("Mobs", "Targets hostile/passive living entities in addition to players.", false);

    private final Setting<Boolean> requireDisabler = bool("RequireDisabler", "Requires Disabler flight to be active before running bursts.", true);

    private final Setting<Boolean> debug = bool("Debug", "Logs MaceKill status and confirmed hits.", false);

    private RunPhase runPhase = RunPhase.IDLE;
    private LivingEntity lockedTarget;
    private MaceBurstRunner.SequencePlan cachedPlan;
    private Vec3d cachedPlayerPos;
    private Vec3d cachedTargetPos;
    private int cachedPlanTick = -100;
    private int nextRetryTick;
    private Runnable pendingPreMovementAction;
    private int tickCounter;
    private int lastHitTick = -100;
    private int lastHitEntityId = -1;
    private double trackedFall;
    private double prevY = Double.NaN;
    private boolean manualTriggerQueued;
    private boolean handlingAttack;
    private String state;

    public MaceKill() {
        super("MaceKill", "High-fall mace smash using Disabler.", Category.COMBAT);
        INSTANCE = this;
    }

    public static MaceKill getInstance() {
        return INSTANCE != null && INSTANCE.isEnabled() ? INSTANCE : null;
    }

    public static boolean onManualAttack(PlayerEntity attacker, Entity target) {
        MaceKill m = getInstance();
        if (m == null || attacker != m.mc.player || !(target instanceof LivingEntity living) || m.handlingAttack) {
            return false;
        }
        return m.handleDirectAttack(living);
    }

    public static void onPlayerPreTickStatic() {
        MaceKill m = getInstance();
        if (m != null) m.onPlayerPreTick();
    }

    public static void onWalkingUpdatePreStatic() {
        MaceKill m = getInstance();
        if (m != null) m.onWalkingUpdatePre();
    }

    public static void onPacketReceivePostStatic(Packet<?> packet) {
        MaceKill m = getInstance();
        if (m != null) m.onReceivePost(packet);
    }

    @Override
    public void onEnable() {
        resetState();
    }

    @Override
    public void onDisable() {
        resetState();
    }

    @Override
    public String getDisplayInfo() {
        return state;
    }

    private int maxPacketBudget() {
        return MaceFlightController.maxBurstPacketCapacity(grimTimerCap.getValue());
    }

    private void onPlayerPreTick() {
        pendingPreMovementAction = null;
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
            resetState();
            return;
        }
        tickCounter++;
        ClientPlayerEntity player = mc.player;

        if (!Double.isNaN(prevY)) {
            double dy = player.getY() - prevY;
            if (player.isOnGround() || dy > 0.0) trackedFall = 0.0;
            else if (dy < 0.0) trackedFall += -dy;
        }
        prevY = player.getY();

        if (!autoAttack.getValue() && mc.options != null && mc.options.attackKey.isPressed()) {
            manualTriggerQueued = true;
        }

        if (!Disabler.isActivelyFlying()) {
            runPhase = RunPhase.IDLE;
            lockedTarget = null;
            if (Disabler.isModuleEnabled()) {
                String d = Disabler.currentStatus();
                setStatus("Disabler: " + (d == null ? "Arming" : d));
            } else {
                setStatus(requireDisabler.getValue() ? "Enable Disabler" : "Ready");
            }
            return;
        }

        int maceSlot = MaceBurstRunner.findBestMaceHotbar(player, autoSwap.getValue());
        if (maceSlot < 0) {
            runPhase = RunPhase.IDLE;
            lockedTarget = null;
            setStatus(autoSwap.getValue() ? "Need hotbar Mace" : "Hold Mace");
            return;
        }
        ItemStack maceStack = player.getInventory().getStack(maceSlot);

        if (!autoAttack.getValue() && !manualTriggerQueued && lockedTarget == null) {
            setStatus("Ready");
            return;
        }

        if (!isValidTarget(lockedTarget)) {
            lockedTarget = findTarget(player);
            runPhase = RunPhase.IDLE;
            if (lockedTarget == null) {
                manualTriggerQueued = false;
                setStatus("Searching");
                return;
            }
        }

        int hurtWait = (lockedTarget.getId() == lastHitEntityId)
                ? Math.max(0, 11 - (tickCounter - lastHitTick)) : 0;

        boolean allowH = horizontal.getValue();
        boolean allowV = vertical.getValue();
        double goalDrop = maximum.getValue() ? 155.0 : height.getValue();
        double maxStep = Math.min(12.0, Math.max(9.85, Disabler.configuredSpeed()));

        if (allowH && allowV) {
            stepBothTeleport(player, lockedTarget, maceStack, goalDrop, maceSlot, hurtWait);
            return;
        }

        MaceHeightPlanner.StrikeTarget spot = MaceHeightPlanner.findStrikeSpot(
                player, lockedTarget, goalDrop, roofPhase.getValue(), netherRoofCap.getValue());
        if (spot == null) {
            setStatus("No clear column");
            return;
        }

        if (!allowH && allowV) {
            stepWalkHorizThenVertTp(player, lockedTarget, spot, maceStack, goalDrop, maxStep, maceSlot, hurtWait);
        } else if (allowH) {
            stepClimbVertThenHorizTp(player, lockedTarget, spot, goalDrop, maxStep, maceSlot, hurtWait);
        } else {
            stepPureNormalFlight(player, lockedTarget, spot, goalDrop, maxStep, maceSlot, hurtWait);
        }
    }

    private void stepBothTeleport(ClientPlayerEntity player, LivingEntity target,
                                  ItemStack maceStack, double goalDrop, int maceSlot, int hurtWait) {
        if (player.isOnGround() || MaceFlightController.lastSentOnGroundState()) {
            cachedPlan = null;
            Disabler.submitAutoMaceMove(0.0, 0.45, 0.0);
            setStatus("Lifting");
            return;
        }
        if (tickCounter < nextRetryTick) {
            return;
        }

        boolean grimCap = grimTimerCap.getValue();
        int banked = MaceFlightController.bankedExtraPackets(grimCap);
        boolean planStale = cachedPlan == null
                || cachedPlayerPos == null || cachedTargetPos == null
                || player.getEntityPos().squaredDistanceTo(cachedPlayerPos) > 0.06
                || target.getEntityPos().squaredDistanceTo(cachedTargetPos) > 0.12
                || tickCounter - cachedPlanTick > 15;

        if (planStale) {
            MaceHeightPlanner.StrikeTarget spot = MaceHeightPlanner.findStrikeSpot(
                    player, target, goalDrop, roofPhase.getValue(), netherRoofCap.getValue());
            if (spot == null) {
                cachedPlan = null;
                nextRetryTick = tickCounter + 8;
                setStatus("No clear column");
                return;
            }
            cachedPlan = MaceBurstRunner.buildVerticalOrFullPlan(
                    player, spot, maceStack, doubleTap.getValue(), returnBack.getValue(),
                    roofPhase.getValue(), netherRoofCap.getValue(), goalDrop, maxPacketBudget());
            cachedPlayerPos = player.getEntityPos();
            cachedTargetPos = target.getEntityPos();
            cachedPlanTick = tickCounter;
            if (cachedPlan == null) {
                nextRetryTick = tickCounter + 10;
                setStatus("No TP path");
                return;
            }
        }

        int neededExtra = Math.max(0, cachedPlan.totalMovePackets() - 1);
        if (banked < neededExtra || hurtWait > 0) {
            MaceFlightController.holdTickForCharge(grimCap);
            setStatus(banked < neededExtra ? ("Charge " + banked + "/" + neededExtra) : "Cooldown");
            return;
        }

        MaceHeightPlanner.StrikeTarget freshSpot = MaceHeightPlanner.findStrikeSpot(
                player, target, goalDrop, roofPhase.getValue(), netherRoofCap.getValue());
        MaceBurstRunner.SequencePlan firePlan = freshSpot == null ? null : MaceBurstRunner.buildVerticalOrFullPlan(
                player, freshSpot, maceStack, doubleTap.getValue(), returnBack.getValue(),
                roofPhase.getValue(), netherRoofCap.getValue(), goalDrop, maxPacketBudget());
        cachedPlan = null;
        if (firePlan == null) {
            nextRetryTick = tickCounter + 6;
            setStatus("No TP path");
            return;
        }
        int freshNeeded = Math.max(0, firePlan.totalMovePackets() - 1);
        if (banked < freshNeeded) {
            cachedPlan = firePlan;
            cachedPlayerPos = player.getEntityPos();
            cachedTargetPos = target.getEntityPos();
            cachedPlanTick = tickCounter;
            MaceFlightController.holdTickForCharge(grimCap);
            setStatus("Charge " + banked + "/" + freshNeeded);
            return;
        }
        queueBurst(player, target, firePlan, maceSlot);
    }

    private void stepWalkHorizThenVertTp(ClientPlayerEntity player, LivingEntity target, MaceHeightPlanner.StrikeTarget spot,
                                         ItemStack maceStack, double goalDrop, double maxStep, int maceSlot, int hurtWait) {
        Vec3d diff = spot.strikePos().subtract(player.getEntityPos());
        if (diff.length() > 0.75 || player.isOnGround() || MaceFlightController.lastSentOnGroundState()) {
            Vec3d goal = spot.strikePos();
            if (player.isOnGround() && goal.y <= player.getY() + 0.3) {
                goal = new Vec3d(goal.x, player.getY() + 0.45, goal.z);
            }
            Vec3d step = MaceHeightPlanner.stepFlight(player, player.getEntityPos(), goal, maxStep);
            Disabler.submitAutoMaceMove(step.x, step.y, step.z);
            setStatus("Moving");
            return;
        }
        MaceBurstRunner.SequencePlan seq = MaceBurstRunner.buildVerticalOrFullPlan(
                player, spot, maceStack, doubleTap.getValue(), false,
                roofPhase.getValue(), netherRoofCap.getValue(), goalDrop, maxPacketBudget());
        if (seq == null) {
            setStatus("Blocked above");
            return;
        }
        boolean grimCap = grimTimerCap.getValue();
        int neededExtra = Math.max(0, seq.totalMovePackets() - 1);
        int banked = MaceFlightController.bankedExtraPackets(grimCap);
        if (banked < neededExtra || hurtWait > 0) {
            MaceFlightController.holdTickForCharge(grimCap);
            setStatus(banked < neededExtra ? ("Charge " + banked + "/" + neededExtra) : "Cooldown");
            return;
        }
        queueBurst(player, target, seq, maceSlot);
    }

    private void stepClimbVertThenHorizTp(ClientPlayerEntity player, LivingEntity target, MaceHeightPlanner.StrikeTarget spot,
                                          double goalDrop, double maxStep, int maceSlot, int hurtWait) {
        double effDrop = Math.min(goalDrop, Math.max(12.0, spot.clearDrop()));
        double apexY = spot.strikePos().y + effDrop;
        double minTriggerY = spot.strikePos().y + 0.6;
        boolean grimCap = grimTimerCap.getValue();

        if (runPhase != RunPhase.DROP_NORMAL) {
            runPhase = RunPhase.CLIMB_NORMAL;
            if (player.getY() < apexY - 0.6) {
                Vec3d upGoal = new Vec3d(player.getX(), apexY, player.getZ());
                Vec3d step = MaceHeightPlanner.stepFlight(player, player.getEntityPos(), upGoal, maxStep);
                if (step.y <= 0.05) {
                    runPhase = RunPhase.DROP_NORMAL;
                } else {
                    Disabler.submitAutoMaceMove(step.x, step.y, step.z);
                    setStatus("Climbing");
                    return;
                }
            } else {
                runPhase = RunPhase.DROP_NORMAL;
            }
        }

        double remainingAboveStrike = player.getY() - spot.strikePos().y;
        if (remainingAboveStrike <= 0.25) {
            runPhase = RunPhase.CLIMB_NORMAL;
            return;
        }

        MaceBurstRunner.SequencePlan hSeq = MaceBurstRunner.buildHorizontalOnlyPlan(
                player, spot, returnBack.getValue(), roofPhase.getValue(), trackedFall, maxPacketBudget());
        int neededExtra = hSeq == null ? 2 : Math.max(0, hSeq.totalMovePackets() - 1);
        double projectedFall = trackedFall + remainingAboveStrike;

        if (remainingAboveStrike <= Math.max(2.2, maxStep * 0.5) && hSeq != null && projectedFall >= Math.min(10.0, effDrop - 1.0)) {
            int banked = MaceFlightController.bankedExtraPackets(grimCap);
            if (banked < neededExtra || hurtWait > 0) {
                MaceFlightController.holdTickForCharge(grimCap);
                setStatus("Charge " + banked + "/" + neededExtra);
                return;
            }
            runPhase = RunPhase.IDLE;
            trackedFall = 0.0;
            queueBurst(player, target, hSeq, maceSlot);
            return;
        }

        double dropTargetY = Math.max(minTriggerY + 1.2, spot.strikePos().y + 1.8);
        double dy = Math.max(-maxStep, dropTargetY - player.getY());
        if (dy >= -0.05) {
            if (hSeq != null) {
                int banked = MaceFlightController.bankedExtraPackets(grimCap);
                if (banked < neededExtra || hurtWait > 0) {
                    MaceFlightController.holdTickForCharge(grimCap);
                    setStatus("Charge " + banked + "/" + neededExtra);
                    return;
                }
                runPhase = RunPhase.IDLE;
                trackedFall = 0.0;
                queueBurst(player, target, hSeq, maceSlot);
                return;
            }
            runPhase = RunPhase.CLIMB_NORMAL;
            return;
        }
        Disabler.submitAutoMaceMove(0.0, dy, 0.0);
        setStatus("Dropping");
    }

    private void stepPureNormalFlight(ClientPlayerEntity player, LivingEntity target, MaceHeightPlanner.StrikeTarget spot,
                                      double goalDrop, double maxStep, int maceSlot, int hurtWait) {
        double effDrop = Math.min(goalDrop, spot.clearDrop());
        Vec3d apex = new Vec3d(spot.strikePos().x, spot.strikePos().y + effDrop, spot.strikePos().z);

        if (runPhase != RunPhase.DROP_NORMAL) {
            runPhase = RunPhase.CLIMB_NORMAL;
            if (player.getEntityPos().distanceTo(apex) > 1.0) {
                Vec3d step = MaceHeightPlanner.stepFlight(player, player.getEntityPos(), apex, maxStep);
                Disabler.submitAutoMaceMove(step.x, step.y, step.z);
                setStatus("Climbing");
                return;
            }
            runPhase = RunPhase.DROP_NORMAL;
        }

        Vec3d toStrike = spot.strikePos().subtract(player.getEntityPos());
        if (toStrike.y >= -0.05) {
            runPhase = RunPhase.CLIMB_NORMAL;
            return;
        }
        if (toStrike.length() <= maxStep && trackedFall + (-toStrike.y) >= 3.0) {
            if (hurtWait > 0) {
                MaceFlightController.holdTickForCharge(grimTimerCap.getValue());
                setStatus("Cooldown");
                return;
            }
            Disabler.submitAutoMaceMove(toStrike.x, toStrike.y, toStrike.z);
            final LivingEntity hitTarget = target;
            final int slot = maceSlot;
            pendingPreMovementAction = () -> {
                MaceBurstRunner.runDirectHit(player, hitTarget, slot, silentSwap.getValue());
                recordHit(hitTarget, trackedFall, 1);
                trackedFall = 0.0;
                runPhase = RunPhase.IDLE;
            };
            setStatus("Striking");
            return;
        }
        Vec3d step = MaceHeightPlanner.stepFlight(player, player.getEntityPos(), spot.strikePos(), maxStep);
        Disabler.submitAutoMaceMove(step.x, step.y, step.z);
        setStatus("Diving");
    }

    private void queueBurst(ClientPlayerEntity player, LivingEntity target, MaceBurstRunner.SequencePlan seq, int maceSlot) {
        pendingPreMovementAction = () -> {
            handlingAttack = true;
            try {
                MaceBurstRunner.runSequence(player, target, seq, maceSlot, silentSwap.getValue());
                recordHit(target, seq.primaryFall(), seq.hits().size());
            } finally {
                handlingAttack = false;
            }
        };
        setStatus((seq.hits().size() >= 2 ? "2xHit " : "Hit ") + (int) Math.round(seq.primaryFall()) + "m");
    }

    private void setStatus(String next) {
        if (debug.getValue() && next != null && !next.equals(state)) {
            com.phantom.Phantom.LOGGER.info("[MaceKill] {}", next);
        }
        state = next;
    }

    private void recordHit(LivingEntity target, double fall, int hits) {
        lastHitTick = tickCounter;
        lastHitEntityId = target.getId();
        manualTriggerQueued = false;
        if (!autoAttack.getValue()) {
            lockedTarget = null;
        }
        if (debug.getValue()) {
            com.phantom.Phantom.LOGGER.info("[MaceKill] hit target={} hits={} fall={} pos={}",
                    target.getName().getString(), hits, String.format("%.1f", fall), mc.player.getEntityPos());
        }
    }

    private boolean handleDirectAttack(LivingEntity target) {
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.world == null || mc.getNetworkHandler() == null) return false;
        if (target instanceof PlayerEntity p && com.phantom.Phantom.FRIEND_MANAGER.isFriend(p)) {
            return false;
        }
        if (Disabler.isActivelyFlying()) {
            lockedTarget = target;
            manualTriggerQueued = true;
            if (!vertical.getValue()) return false;
            int maceSlot = MaceBurstRunner.findBestMaceHotbar(player, autoSwap.getValue());
            if (maceSlot < 0) return false;
            ItemStack maceStack = player.getInventory().getStack(maceSlot);
            double goalDrop = maximum.getValue() ? 155.0 : height.getValue();
            MaceHeightPlanner.StrikeTarget spot = MaceHeightPlanner.findStrikeSpot(
                    player, target, goalDrop, roofPhase.getValue(), netherRoofCap.getValue());
            if (spot == null) return false;
            boolean grimCap = grimTimerCap.getValue();
            MaceBurstRunner.SequencePlan seq = MaceBurstRunner.buildVerticalOrFullPlan(
                    player, spot, maceStack, doubleTap.getValue(), returnBack.getValue(),
                    roofPhase.getValue(), netherRoofCap.getValue(), goalDrop, maxPacketBudget());
            if (seq != null && !MaceFlightController.lastSentOnGroundState()
                    && MaceFlightController.bankedExtraPackets(grimCap) >= seq.totalMovePackets() - 1) {
                handlingAttack = true;
                try {
                    MaceBurstRunner.runSequence(player, target, seq, maceSlot, silentSwap.getValue());
                    recordHit(target, seq.primaryFall(), seq.hits().size());
                    return true;
                } finally {
                    handlingAttack = false;
                }
            }
            return false;
        }
        if (requireDisabler.getValue()) return false;
        if (!(player.getMainHandStack().getItem() instanceof MaceItem)) return false;
        if (!vertical.getValue()) return false;

        ClientWorld level = (ClientWorld) player.getEntityWorld();
        Box unit = player.getDimensions(EntityPose.STANDING).getBoxAt(Vec3d.ZERO);
        double goalDrop = maximum.getValue() ? 160.0 : height.getValue();
        double blocks = MaceHeightPlanner.findClearApexDrop(player, level, unit, player.getEntityPos(), player.getEntityPos(), goalDrop, roofPhase.getValue());
        if (blocks < 2.0) return false;

        List<Vec3d> up = MacePathfinder.subdivideClean(player, level, unit, player.getEntityPos(),
                player.getEntityPos().add(0, blocks, 0), 20, roofPhase.getValue());
        List<Vec3d> down = up == null ? null : MacePathfinder.subdivideClean(player, level, unit,
                player.getEntityPos().add(0, blocks, 0), player.getEntityPos(), 20, roofPhase.getValue());
        if (up == null || down == null) return false;
        handlingAttack = true;
        try {
            for (Vec3d p : up) {
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(p.x, p.y, p.z, false, false));
            }
            for (Vec3d p : down) {
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(p.x, p.y, p.z, false, false));
            }
        } finally {
            handlingAttack = false;
        }
        return false;
    }

    private void onWalkingUpdatePre() {
        if (pendingPreMovementAction == null) return;
        Runnable action = pendingPreMovementAction;
        pendingPreMovementAction = null;
        action.run();
    }

    private void onReceivePost(Packet<?> packet) {
        if (mc.player == null || mc.world == null) return;
        if (packet instanceof PlayerPositionLookS2CPacket) {
            runPhase = RunPhase.IDLE;
            trackedFall = 0.0;
        } else if (debug.getValue() && tickCounter - lastHitTick <= 10) {
            if (packet instanceof EntityDamageS2CPacket dmg && dmg.entityId() == lastHitEntityId) {
                com.phantom.Phantom.LOGGER.info("[MaceKill] damage-confirmed entity={}", lastHitEntityId);
            } else if (packet instanceof EntityStatusS2CPacket ev
                    && ev.getStatus() == 35 && ev.getEntity(mc.world) != null
                    && ev.getEntity(mc.world).getId() == lastHitEntityId) {
                com.phantom.Phantom.LOGGER.info("[MaceKill] totem-popped entity={}", lastHitEntityId);
            }
        }
    }

    @Subscribe
    private void onGameLeft(GameLeftEvent event) {
        resetState();
    }

    private LivingEntity findTarget(ClientPlayerEntity self) {
        double rSq = maxRange.getValue() * maxRange.getValue();
        Vec3d look = self.getRotationVector();
        Vec3d eye = self.getEyePos();
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;
            double dSq = self.squaredDistanceTo(living);
            if (dSq > rSq) continue;
            double score = Math.sqrt(dSq);
            if (!autoAttack.getValue()) {
                Vec3d dir = living.getBoundingBox().getCenter().subtract(eye).normalize();
                score -= look.dotProduct(dir) * 12.0;
            }
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == null || entity == mc.player || !entity.isAlive() || entity.isRemoved()) return false;
        if (entity.isSpectator() || entity.isInvulnerable()) return false;
        if (mc.player.squaredDistanceTo(entity) > maxRange.getValue() * maxRange.getValue()) return false;
        if (entity instanceof PlayerEntity p) {
            return !com.phantom.Phantom.FRIEND_MANAGER.isFriend(p);
        }
        return mobs.getValue();
    }

    private void resetState() {
        runPhase = RunPhase.IDLE;
        lockedTarget = null;
        cachedPlan = null;
        cachedPlayerPos = null;
        cachedTargetPos = null;
        cachedPlanTick = -100;
        nextRetryTick = 0;
        pendingPreMovementAction = null;
        manualTriggerQueued = false;
        handlingAttack = false;
        trackedFall = 0.0;
        prevY = Double.NaN;
        state = null;
    }
}
