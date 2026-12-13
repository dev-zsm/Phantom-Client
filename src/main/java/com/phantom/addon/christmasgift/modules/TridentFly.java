package com.phantom.addon.christmasgift.modules;

import com.phantom.addon.christmasgift.util.GameLeftEvent;
import com.phantom.event.impl.network.PacketEvent;

import com.phantom.settings.Setting;

import com.phantom.modules.Module;
import com.phantom.event.system.Subscribe;

import net.minecraft.client.MinecraftClient;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import com.phantom.addon.christmasgift.compat.McCompat;
import com.phantom.mixin.christmasgift.ClientLevelAccessor;
import com.phantom.addon.christmasgift.util.HighwayDetector;

import java.util.ArrayDeque;

/**
 * Riptide trident + elytra flight module ported 1:1 from Arketamine.
 */
public class TridentFly extends Module {
    private static final int CHEST_MENU_SLOT = 6;
    private static final int OFFHAND_SWAP_BUTTON = 40;
    private static final int MIN_PUSH_TICKS = 3;
    private static final long MIN_PUSH_MS = 465L;
    private static final double DIP_VY = -0.06;
    private static final double DIP_COUNTS = -0.0325;
    private static final double DUE_TICKS = 40.0;
    private static final int NO_LIMIT = 720;
    private static final int MAX_HELD_PONGS = 256;
    private static final float[] PUSH_PITCHES = {0.0F, -1.0F, -2.0F, -3.0F, -5.0F, -10.0F, -15.0F, -20.0F, -30.0F};
    private static final float[] HIGHWAY_PUSH_PITCHES = {0.0F, -1.0F, 1.0F, -2.0F, 2.0F, -3.0F};
    private static final float[] OLD_TRIG = new float[65536];
    private static final ArrayDeque<CommonPongC2SPacket> heldPongs = new ArrayDeque<>();
    private static Object pongHolder;
    private static long holdPongsUntilMs;
    private static boolean flushingPongs;
    private static TridentFly INSTANCE;

    static {
        for (int i = 0; i < OLD_TRIG.length; i++) {
            OLD_TRIG[i] = (float) Math.sin(i * Math.PI * 2.0 / 65536.0);
        }
    }

    private static float oldSin(float v) { return OLD_TRIG[(int) (v * 10430.378F) & 65535]; }
    private static float oldCos(float v) { return OLD_TRIG[(int) (v * 10430.378F + 16384.0F) & 65535]; }

    private final Setting<Boolean> autoTakeoff = bool("AutoTakeoff", "Automatically equips an elytra and takes off when toggled.", true);

    private final Setting<Integer> maxSpeed = num("MaxSpeed", "Maximum horizontal flight speed in blocks per second (720 = unlimited).", 80, 1, 720);

    private final Setting<Boolean> hover = bool("Hover", "Holds position in place when no movement keys are pressed.", true);

    private final Setting<Boolean> highwayFly = bool("HighwayFly", "Locks flight onto a highway axis and keeps elevation safely inside the tunnel.", false).setPage("Highway");

    private final Setting<HighwayDetector.Highway> highway = mode("Highway", "Target highway axis (AUTO detects paved obsidian/bedrock).", HighwayDetector.Highway.AUTO).setPage("Highway").setVisibility(v -> highwayFly.getValue());

    private final Setting<Boolean> autoCenter = bool("AutoCenter", "Automatically steers back toward the center of the highway corridor.", true).setPage("Highway").setVisibility(v -> highwayFly.getValue());

    private final Setting<Integer> tunnelHeight = num("TunnelHeight", "Expected highway tunnel height in blocks.", 3, 2, 6).setPage("Highway").setVisibility(v -> highwayFly.getValue());

    private final double[] gv = new double[3];
    private final double[] gv2 = new double[3];

    private double target, lastSentY = Double.NaN, pushStrength = 3.0;
    private double tvx, tvy, tvz, pvx, pvy, pvz;
    private long lastPushMs, lastMoveSentMs, lastSureMs, groundNearSinceMs = -1L, windowStart;
    private int ticks, lastPushTick = -100, lastSetbackTick = -100, hoverDropTick = -100, recoverUntilTick = -100;
    private int airborneTicks, setbackStreak, sentDipRun, serverSlot, trackedServerSlot = -1, planCarpetY, climbing;
    private float realYaw, realPitch, lockedYaw, lockedPitch, plannedDirYaw, movementYaw, movementPitch;
    private float steeringYaw, steeringPitch, bestYaw, bestPitch;
    private float highwayYaw, activeSteerYaw;
    private double highwayOriginX, highwayOriginZ;
    private int highwayFloorY;
    private double corridorFloorTop, corridorRoofBottom, safeMinY, safeMaxY;
    private boolean highwayCorridorValid;
    private boolean pushNext, burstAfterTick, restoreAfterTick, hovering, planDirect, horizKeys, plannedUp;
    private boolean sentFloating = true, dipStarted, teleportAnswer, answerSending, sendingNested;
    private boolean steeringPhysics, steeringPacketPending;
    private volatile boolean setbackSeen;
    private Vec3d savedVelocity;
    private Hotbar items;

    public TridentFly() {
        super("TridentFly", "Lets you fly with riptide tridents and an elytra.", Category.MOVEMENT);
        INSTANCE = this;
    }

    public static TridentFly getInstance() {
        return INSTANCE != null && INSTANCE.isEnabled() ? INSTANCE : null;
    }

    @Override
    public String getDisplayInfo() {
        if (mc.player == null) return null;
        if (!mc.player.isGliding()) return autoTakeoff.getValue() ? "taking off" : "not gliding";
        String prefix = highwayFly.getValue() ? "hw " : "";
        return hovering ? prefix + "hover" : prefix + String.format("%.0f b/s", mc.player.getVelocity().horizontalLength() * 20.0);
    }

    private int selectedSlot() {
        return mc.player.getInventory().getSelectedSlot();
    }

    private int currentServerSlot() {
        return trackedServerSlot >= 0 ? trackedServerSlot : serverSlot;
    }

    private void holdSlot(int slot) {
        if (mc.getNetworkHandler() != null && slot >= 0 && slot != currentServerSlot()) {
            mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
            serverSlot = slot;
            trackedServerSlot = slot;
        }
    }

    @Override
    public void onEnable() {
        ticks = airborneTicks = setbackStreak = 0;
        lastPushTick = lastSetbackTick = hoverDropTick = recoverUntilTick = -100;
        lastPushMs = 0L;
        pushNext = burstAfterTick = restoreAfterTick = hovering = setbackSeen = false;
        steeringPhysics = steeringPacketPending = highwayCorridorValid = false;
        target = mc.player == null ? 0.0 : Math.round(mc.player.getY()) + 0.03;
        if (mc.player != null) {
            serverSlot = selectedSlot();
            trackedServerSlot = serverSlot;
            movementYaw = mc.player.getYaw();
            movementPitch = mc.player.getPitch();
            activeSteerYaw = movementYaw;
            if (mc.world != null) {
                initHighwayState();
                if (highwayFly.getValue()) target = computeHighwayTargetY();
            }
        } else {
            trackedServerSlot = -1;
        }
        resetFloatTracker();
    }

    @Override
    public void onDisable() {
        if (mc.player != null) {
            if (restoreAfterTick || pushNext) holdSlot(selectedSlot());
            if (hovering && savedVelocity != null) mc.player.setVelocity(savedVelocity);
        }
        pushNext = burstAfterTick = restoreAfterTick = hovering = false;
        steeringPhysics = steeringPacketPending = highwayCorridorValid = false;
        releasePongs(this);
    }

    @Subscribe(priority = 200)
    private void onGameLeft(GameLeftEvent event) {
        hoverDropTick = -100;
        trackedServerSlot = -1;
        hovering = steeringPhysics = steeringPacketPending = pushNext = burstAfterTick = restoreAfterTick = false;
        highwayCorridorValid = false;
        releasePongs(this);
    }

    public void onPlayerPreTick() {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;
        ticks++;
        if (!sentFloating && System.currentTimeMillis() - lastMoveSentMs >= 100L) {
            markSure(lastMoveSentMs);
            dipStarted = false;
        }

        if (setbackSeen) {
            setbackSeen = false;
            setbackStreak = ticks - lastSetbackTick <= 60 ? setbackStreak + 1 : 1;
            lastSetbackTick = ticks;
            sentFloating = true;
            dipStarted = false;
            sentDipRun = 0;
            if (hovering) savedVelocity = mc.player.getVelocity();
            if (pushNext) {
                pushNext = false;
                restoreAfterTick = true;
                movementYaw = mc.player.getYaw();
                movementPitch = mc.player.getPitch();
            }
            if (setbackStreak >= 3 && recoverUntilTick < ticks) recoverUntilTick = ticks + 40;
        }

        if (!pushNext && !burstAfterTick && !restoreAfterTick) {
            serverSlot = currentServerSlot() >= 0 ? currentServerSlot() : selectedSlot();
        }
        if (ticks < recoverUntilTick) {
            pushNext = burstAfterTick = false;
            holdSlot(selectedSlot());
            releasePongs(this);
            return;
        }

        if (!mc.player.isGliding()) {
            if (pushNext) restoreAfterTick = true;
            pushNext = hovering = false;
            movementYaw = mc.player.getYaw();
            movementPitch = mc.player.getPitch();
            target = Math.round(mc.player.getY()) + 0.03;
            if (autoTakeoff.getValue()) attemptTakeoff();
            return;
        }

        double y = mc.player.getY();
        double vy = mc.player.getVelocity().y;
        boolean up = mc.options.jumpKey.isPressed();
        boolean down = mc.options.sneakKey.isPressed();
        int climb = up != down ? (up ? 1 : -1) : 0;
        boolean hwMode = highwayFly.getValue();
        if (hwMode) {
            updateHighwayCorridor();
            target = climb != 0 ? MathHelper.clamp(y, safeMinY, safeMaxY) : computeHighwayTargetY();
        } else {
            highwayCorridorValid = false;
            if (climb != 0) {
                target = y;
            } else if (climbing != 0) {
                target = vy > 0.0 ? Math.ceil(y + vy * vy / 0.12 - 0.03) + 0.03
                        : (vy < -0.1 ? Math.floor(y + 1.5 * vy + 0.03) + 0.03 : Math.floor(y + 0.5) + 0.03);
            }
        }

        climbing = climb;
        realYaw = mc.player.getYaw();
        realPitch = mc.player.getPitch();
        int side = (mc.options.rightKey.isPressed() ? 1 : 0) - (mc.options.leftKey.isPressed() ? 1 : 0);
        int fwd = (mc.options.forwardKey.isPressed() ? 1 : 0) - (mc.options.backKey.isPressed() ? 1 : 0);
        boolean steer = hover.getValue();
        boolean keys;
        float steerYaw;
        boolean wasHovering = hovering;
        if (hwMode) {
            boolean blocked = isHighwayBlockedAhead();
            boolean braking = mc.options.backKey.isPressed();
            keys = !braking && !blocked;
            horizKeys = keys;
            hovering = steer && !keys && climb == 0;
            steerYaw = highwayYaw + computeHighwayYawCorrection() + side * 8.0F;
        } else {
            keys = side != 0 || fwd != 0;
            horizKeys = keys;
            float offset = steer ? (float) Math.toDegrees(Math.atan2(side, fwd)) : 0.0F;
            steerYaw = realYaw + offset;
            hovering = steer && !keys && climb == 0;
        }
        if (hovering && wasHovering && !pushNext && !burstAfterTick && antiFloatDue()) {
            hovering = false;
            hoverDropTick = ticks;
        }

        if (hovering) {
            movementYaw = realYaw;
            movementPitch = realPitch;
            if (!wasHovering) savedVelocity = mc.player.getVelocity();
            if (pushNext) {
                pushNext = false;
                restoreAfterTick = true;
            }
        } else {
            activeSteerYaw = steerYaw;
            smartTick(y, steerYaw);
        }
    }

    private void attemptTakeoff() {
        if (!ensureElytraEquipped()) return;
        if (mc.player.isOnGround()) {
            airborneTicks = 0;
            mc.player.jump();
        } else if (!mc.player.isTouchingWater() && !mc.player.isInLava()
                && ++airborneTicks >= 2 && mc.player.checkGliding()) {
            mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(
                    mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
            target = highwayFly.getValue() ? computeHighwayTargetY() : mc.player.getY() + 30.0;
        }
    }

    private boolean ensureElytraEquipped() {
        if (mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA)) return true;
        if (mc.interactionManager == null || mc.player.currentScreenHandler != mc.player.playerScreenHandler) return false;

        int foundSlot = -1;
        boolean inOffhand = mc.player.getOffHandStack().isOf(Items.ELYTRA);
        if (!inOffhand) {
            for (int i = 0; i < 36; i++) {
                if (mc.player.getInventory().getStack(i).isOf(Items.ELYTRA)) {
                    foundSlot = i;
                    break;
                }
            }
            if (foundSlot < 0) return false;
        }

        int containerId = mc.player.currentScreenHandler.syncId;
        if (inOffhand) {
            McCompat.swapSlot(mc.interactionManager, containerId, CHEST_MENU_SLOT, OFFHAND_SWAP_BUTTON, mc.player);
        } else if (foundSlot < 9) {
            McCompat.swapSlot(mc.interactionManager, containerId, CHEST_MENU_SLOT, foundSlot, mc.player);
        } else {
            McCompat.pickupSlot(mc.interactionManager, containerId, foundSlot, 0, mc.player);
            McCompat.pickupSlot(mc.interactionManager, containerId, CHEST_MENU_SLOT, 0, mc.player);
            McCompat.pickupSlot(mc.interactionManager, containerId, foundSlot, 0, mc.player);
        }
        return mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA);
    }

    @Subscribe(priority = 200)
    private void onPacketReceive(PacketEvent.Receive event) {
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket) {
            setbackSeen = true;
        }
    }

    /**
     * Wire-level send cancellation check matching Arketamine's {@code MixinClientConnection} order.
     */
    public static boolean onWireSendCheck(Packet<?> packet) {
        if (packet instanceof CommonPongC2SPacket pong) {
            synchronized (heldPongs) {
                if (isHoldingPongs()) {
                    if (heldPongs.size() >= MAX_HELD_PONGS) {
                        releasePongsStatic(pongHolder);
                        return false;
                    }
                    heldPongs.addLast(pong);
                    return true;
                }
            }
        }
        TridentFly m = getInstance();
        MinecraftClient client = MinecraftClient.getInstance();
        if (m == null || client.player == null || !client.isOnThread()) return false;
        if (m.steeringPacketPending && packet instanceof PlayerMoveC2SPacket) {
            return false;
        }
        if (packet instanceof TeleportConfirmC2SPacket) {
            m.releasePongs(m);
            m.teleportAnswer = true;
        } else if (m.teleportAnswer && packet instanceof PlayerMoveC2SPacket move && move.changesPosition()) {
            m.teleportAnswer = false;
            m.answerSending = true;
            return false;
        }

        if (m.hovering && !m.burstAfterTick && packet instanceof PlayerMoveC2SPacket move) {
            if (move.changesPosition()) {
                m.sendNested(new PlayerMoveC2SPacket.LookAndOnGround(
                        move.getYaw(m.realYaw), move.getPitch(m.realPitch), move.isOnGround(), move.horizontalCollision()));
            }
            return true;
        } else if (packet instanceof PlayerInteractItemC2SPacket || packet instanceof PlayerInteractBlockC2SPacket) {
            long now = System.currentTimeMillis();
            if (now - m.windowStart >= 300L) m.windowStart = now;
        }
        return false;
    }

    /**
     * Wire-level in-place replacement of steering {@link PlayerMoveC2SPacket} packets.
     */
    public static Packet<?> replaceSteeringPacket(Packet<?> packet) {
        TridentFly m = getInstance();
        if (m == null || MinecraftClient.getInstance().player == null) return packet;
        if (m.steeringPacketPending && packet instanceof PlayerMoveC2SPacket move) {
            m.steeringPacketPending = false;
            return move.changesPosition()
                    ? new PlayerMoveC2SPacket.Full(move.getX(0.0), move.getY(0.0), move.getZ(0.0),
                            m.steeringYaw, m.steeringPitch, move.isOnGround(), move.horizontalCollision())
                    : new PlayerMoveC2SPacket.LookAndOnGround(m.steeringYaw, m.steeringPitch,
                            move.isOnGround(), move.horizontalCollision());
        }
        return packet;
    }

    /**
     * Wire-level post-send callback matching Arketamine's {@code MixinClientConnection}.
     */
    public static void onWirePacketSent(Packet<?> packet) {
        TridentFly m = getInstance();
        if (m == null || MinecraftClient.getInstance().player == null) return;
        if (packet instanceof UpdateSelectedSlotC2SPacket carry) {
            m.trackedServerSlot = carry.getSelectedSlot();
            return;
        }
        if (packet instanceof PlayerMoveC2SPacket move) {
            m.handleSentMove(move);
        }
    }

    private void handleSentMove(PlayerMoveC2SPacket packet) {
        if (answerSending) {
            answerSending = false;
            if (packet.changesPosition()) lastSentY = packet.getY(lastSentY);
        } else {
            trackSentMove(packet);
        }
    }

    private void sendNested(Packet<?> packet) {
        if (sendingNested || mc.getNetworkHandler() == null) return;
        sendingNested = true;
        try {
            mc.getNetworkHandler().sendPacket(packet);
        } finally {
            sendingNested = false;
        }
    }

    private static void holdPongsFor(Object owner, long durationMs) {
        synchronized (heldPongs) {
            pongHolder = owner;
            holdPongsUntilMs = Math.max(holdPongsUntilMs, System.currentTimeMillis() + durationMs);
        }
    }

    private void releasePongs(Object owner) {
        releasePongsStatic(owner);
    }

    private static void releasePongsStatic(Object owner) {
        ArrayDeque<CommonPongC2SPacket> toFlush = null;
        synchronized (heldPongs) {
            if (pongHolder != owner && owner != null) return;
            pongHolder = null;
            holdPongsUntilMs = 0L;
            if (flushingPongs) return;
            if (!heldPongs.isEmpty()) {
                flushingPongs = true;
                toFlush = new ArrayDeque<>(heldPongs);
                heldPongs.clear();
            }
        }
        if (toFlush == null) return;
        final ArrayDeque<CommonPongC2SPacket> flushBatch = toFlush;
        MinecraftClient client = MinecraftClient.getInstance();
        Runnable flushTask = () -> {
            try {
                var con = client.getNetworkHandler();
                while (!flushBatch.isEmpty()) {
                    CommonPongC2SPacket pong = flushBatch.pollFirst();
                    if (con != null && con.getConnection().isOpen()) con.sendPacket(pong);
                }
            } finally {
                synchronized (heldPongs) {
                    flushingPongs = false;
                }
            }
        };
        if (client.isOnThread()) flushTask.run();
        else client.execute(flushTask);
    }

    private static boolean isHoldingPongs() {
        synchronized (heldPongs) {
            if (pongHolder == null) return false;
            if (System.currentTimeMillis() < holdPongsUntilMs) return true;
            releasePongsStatic(pongHolder);
            return false;
        }
    }

    public void onPlayerPostTick() {
        if (mc.player == null) return;
        if (hovering && savedVelocity != null) mc.player.setVelocity(savedVelocity);
        if (restoreAfterTick) {
            restoreAfterTick = false;
            holdSlot(selectedSlot());
            releasePongs(this);
        }
        if (!burstAfterTick) return;
        burstAfterTick = false;
        if (setbackSeen) return;

        tvx = pvx;
        tvy = pvy;
        tvz = pvz;
        Vec3d v = mc.player.getVelocity();
        pushStrength = riptideBoost() / 20.0;
        bestPush(v.x, v.y, v.z, plannedUp, mc.player.getY(), activeSteerYaw);
        lockedYaw = plannedDirYaw + MathHelper.wrapDegrees(bestYaw - plannedDirYaw);
        lockedPitch = bestPitch;
        double after = glideStep(v.add(pushVector(lockedYaw, lockedPitch, pushStrength)), lockedYaw, lockedPitch).horizontalLength();
        if (underCap(after) && planColumn(mc.player.getY()) && levelLookClear() && paperWindowOk(0L)) {
            sendBurst();
            pushNext = true;
        }
    }

    public boolean handleHoverTravel() {
        if (!hovering || mc.player == null) return false;
        mc.player.setVelocity(Vec3d.ZERO);
        mc.player.onLanding();
        mc.player.fallDistance = 0.0F;
        return true;
    }

    public boolean beginSteeringTravel() {
        if (mc.player == null || hovering || !mc.player.isGliding()) return false;
        steeringYaw = movementYaw;
        steeringPitch = movementPitch;
        realYaw = mc.player.getYaw();
        realPitch = mc.player.getPitch();
        mc.player.setYaw(steeringYaw);
        mc.player.setPitch(steeringPitch);
        steeringPhysics = true;
        return true;
    }

    public void endSteeringTravel() {
        if (!steeringPhysics || mc.player == null) return;
        mc.player.setYaw(realYaw);
        mc.player.setPitch(realPitch);
        steeringPhysics = false;
        steeringPacketPending = true;
    }

    private void smartTick(double y, float steerYaw) {
        Vec3d m = mc.player.getVelocity();
        pushStrength = riptideBoost() / 20.0;
        double s = m.horizontalLength() + (horizKeys ? pushStrength : 0.0);
        double rad = Math.toRadians(steerYaw);
        tvx = -Math.sin(rad) * s;
        tvz = Math.cos(rad) * s;
        tvy = vyStar(y);
        if (pushNext) {
            pushNext = false;
            push(lockedYaw, lockedPitch);
            restoreAfterTick = true;
            movementYaw = lockedYaw;
            movementPitch = lockedPitch;
            return;
        }

        float yaw = steerYaw;
        float pitch = pitchFor(m.x, m.y, m.z, yaw, tvy);
        if (pushReady(50L)) {
            boolean up = pushPathClear(m, yaw, -15.0F);
            glide(m.x, m.y, m.z, yaw, 90.0F, gv2);
            double ldx = gv2[0], ldy = gv2[1], ldz = gv2[2];
            double nextY = y + ldy;
            double pushCost = bestPush(ldx, ldy, ldz, up, nextY, steerYaw);
            if (pushCost < Double.MAX_VALUE) {
                glide(ldx + pushX(bestYaw, bestPitch), ldy + pushY(bestPitch), ldz + pushZ(bestYaw, bestPitch), bestYaw, bestPitch, gv);
                if (!underCap(Math.hypot(gv[0], gv[2]))) pushCost = Double.MAX_VALUE;
            }
            glide(m.x, m.y, m.z, yaw, pitch, gv);
            double g1x = gv[0], g1y = gv[1], g1z = gv[2];
            float yaw2 = glideYaw(g1x, g1z);
            glide(g1x, g1y, g1z, yaw2, pitchFor(g1x, g1y, g1z, yaw2, tvy), gv);
            double waitCost = cost(gv[0], gv[1], gv[2], true);
            boolean safeDiveY = !highwayFly.getValue() || !highwayCorridorValid
                    || (nextY >= safeMinY && nextY <= safeMaxY);
            if (pushCost < waitCost) {
                if (safeDiveY && planColumn(nextY) && paperWindowOk(60L)) {
                    pitch = 90.0F;
                    plannedUp = up;
                    plannedDirYaw = yaw;
                    pvx = tvx;
                    pvy = climbing == 0 ? vyStar(nextY) : tvy;
                    pvz = tvz;
                    burstAfterTick = true;
                } else {
                    float seek = bandSeekPitch(m, y, yaw);
                    if (!Float.isNaN(seek)) pitch = seek;
                }
            }
        }

        if (!burstAfterTick && climbing == 0 && Math.abs(target - y) < 0.1 && inWaterBand(y) && pushReady(100L)
                && m.horizontalLength() * 0.98 + pushStrength <= speedCap() + 1.0E-6) {
            pitch = pitchFor(m.x, m.y, m.z, yaw, (target - y + 0.0784) / 1.98);
        }
        if (!burstAfterTick && antiFloatDue() && (!highwayFly.getValue() || !highwayCorridorValid || y > safeMinY + 0.15)) {
            pitch = pitchFor(m.x, m.y, m.z, yaw, DIP_VY);
        }
        movementYaw = yaw + (ticks % 2 == 0 ? 0.001F : -0.001F);
        movementPitch = pitch;
    }

    private boolean planColumn(double y) {
        double over = y - Math.floor(y - 1.889);
        if (over < 1.895 || over >= 2.09 || !offhandSafe()) return false;
        Hotbar found = findItems();
        if (found == null) return false;

        int px = MathHelper.floor(mc.player.getX());
        int pz = MathHelper.floor(mc.player.getZ());
        int carpetY = MathHelper.floor(y - 1.889);
        if (carpetY + 1 > mc.world.getTopYInclusive()) return false;
        if (!mc.world.getBlockState(new BlockPos(px, carpetY + 1, pz)).isAir()) return false;

        BlockPos carpetPos = new BlockPos(px, carpetY, pz);
        var carpetCell = mc.world.getBlockState(carpetPos);
        items = found;
        planCarpetY = carpetY;
        planDirect = !carpetCell.isAir();
        return planDirect
                ? carpetCell.isSideSolidFullSquare(mc.world, carpetPos, Direction.UP)
                        && carpetCell.getBlock().getDefaultState().isFullCube(mc.world, BlockPos.ORIGIN)
                : found.block >= 0;
    }

    private boolean offhandSafe() {
        ItemStack offhand = mc.player.getOffHandStack();
        return offhand.isEmpty() || offhand.isOf(Items.TOTEM_OF_UNDYING);
    }

    private int nextSequence() {
        try (var prediction = ((ClientLevelAccessor) mc.world).tridentfly$getBlockStatePredictionHandler().incrementSequence()) {
            return prediction.getSequence();
        }
    }

    private void sendOffhandSwap() {
        mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN, 0));
    }

    private void sendInventoryResync(int hotbarSlot) {
        if (hotbarSlot < 0 || hotbarSlot > 8 || mc.player.isSprinting()
                || mc.player.currentScreenHandler != mc.player.playerScreenHandler) return;
        mc.player.playerScreenHandler.nextRevision();
        McCompat.swapSlot(mc.interactionManager, 0, 36 + hotbarSlot, hotbarSlot, mc.player);
    }

    private void sendBurst() {
        var con = mc.getNetworkHandler();
        if (con == null || items == null || !offhandSafe()) return;
        int px = MathHelper.floor(mc.player.getX());
        int pz = MathHelper.floor(mc.player.getZ());
        int oldServerSlot = currentServerSlot();
        holdPongsFor(this, 1000L);
        boolean placedPad = false;
        if (!planDirect && items.block >= 0) {
            holdSlot(items.block);
            sendOffhandSwap();
            con.sendPacket(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, topOf(px, planCarpetY, pz), nextSequence()));
            sendOffhandSwap();
            placedPad = true;
        }
        holdSlot(items.bucket);
        sendOffhandSwap();
        con.sendPacket(new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, nextSequence(),
                placedPad ? movementYaw : lockedYaw, 90.0F));
        sendOffhandSwap();
        sendInventoryResync(items.bucket);
        if (oldServerSlot == items.trident) holdSlot(items.trident == 0 ? 1 : 0);
        holdSlot(items.trident);
    }

    private static BlockHitResult topOf(int x, int y, int z) {
        return new BlockHitResult(new Vec3d(x + 0.5, y + 1.0, z + 0.5), Direction.UP, new BlockPos(x, y, z), false);
    }

    private void push(float yaw, float pitch) {
        var con = mc.getNetworkHandler();
        if (con == null || items == null) return;
        if (items.useItem >= 0) {
            holdSlot(items.useItem);
            con.sendPacket(new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, nextSequence(), yaw, pitch));
            holdSlot(items.trident);
        }
        con.sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, Direction.DOWN, 0));

        float strength = EnchantmentHelper.getTridentSpinAttackStrength(mc.player.getInventory().getStack(items.trident), mc.player);
        float yawRad = yaw * ((float) Math.PI / 180.0F);
        float pitchRad = pitch * ((float) Math.PI / 180.0F);
        float cos = oldCos(pitchRad);
        float x = -oldSin(yawRad) * cos;
        float y = -oldSin(pitchRad);
        float z = oldCos(yawRad) * cos;
        float mult = strength / (float) Math.sqrt(x * x + y * y + z * z);
        mc.player.addVelocity(x * mult, mc.player.verticalCollision ? 0.0 : y * mult, z * mult);
        lastPushTick = ticks;
        lastPushMs = System.currentTimeMillis();
    }

    private double riptideBoost() {
        int slot = items != null ? items.trident : pickTrident();
        if (slot < 0) return 60.0;
        float level = EnchantmentHelper.getTridentSpinAttackStrength(mc.player.getInventory().getStack(slot), mc.player);
        return level > 0.0F ? level * 20.0F : 60.0;
    }

    private int pickTrident() {
        int best = -1;
        float bestLevel = 0.0F;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isOf(Items.TRIDENT)) continue;
            float level = EnchantmentHelper.getTridentSpinAttackStrength(stack, mc.player);
            if (level > bestLevel) {
                bestLevel = level;
                best = i;
            }
        }
        return best;
    }

    private boolean fakeBlockItem(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && !stack.isOf(Items.WATER_BUCKET)
                && item.getBlock().getDefaultState().isFullCube(mc.world, BlockPos.ORIGIN);
    }

    private Hotbar findItems() {
        int trident = pickTrident();
        int bucket = -1, useItem = -1, block = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isOf(Items.TRIDENT)) continue;
            if (stack.isOf(Items.WATER_BUCKET)) {
                bucket = i;
            } else if (useItem >= 0 || !stack.isOf(Items.SPYGLASS) && !stack.isOf(Items.SHIELD) && !stack.isOf(Items.GOAT_HORN)) {
                if (block < 0 && fakeBlockItem(stack)) block = i;
            } else {
                useItem = i;
            }
        }
        return trident < 0 || bucket < 0 ? null : new Hotbar(trident, bucket, useItem, block);
    }

    private void markSure(long ms) {
        if (ms > lastSureMs) lastSureMs = ms;
    }

    private double ticksSinceSure(long now) {
        return (now - lastSureMs) / 50.0;
    }

    private void resetFloatTracker() {
        long now = System.currentTimeMillis();
        sentFloating = true;
        dipStarted = false;
        sentDipRun = 0;
        lastSentY = Double.NaN;
        lastMoveSentMs = lastSureMs = now;
        groundNearSinceMs = -1L;
    }

    private void trackSentMove(PlayerMoveC2SPacket packet) {
        long now = System.currentTimeMillis();
        boolean due = sentFloating && ticksSinceSure(now) >= DUE_TICKS;
        double dy = 0.0;
        if (packet.changesPosition()) {
            double y = packet.getY(lastSentY);
            if (!Double.isNaN(lastSentY)) dy = y - lastSentY;
            lastSentY = y;
        }

        double x = packet.getX(mc.player.getX());
        double y = Double.isNaN(lastSentY) ? mc.player.getY() : lastSentY;
        double z = packet.getZ(mc.player.getZ());
        if (!(dy < DIP_COUNTS) && !realBlocksAround(x, y, z)) {
            if (!sentFloating && now - lastMoveSentMs >= 100L) markSure(lastMoveSentMs);
            sentDipRun = 0;
            sentFloating = true;
            dipStarted = false;
        } else {
            sentDipRun++;
            if (sentDipRun == 1 && due) dipStarted = true;
            if (sentDipRun >= 2) {
                markSure(now);
                dipStarted = false;
            }
            sentFloating = false;
        }

        if (realGroundWithin(x, y, z, 1.5)) {
            if (groundNearSinceMs < 0L) groundNearSinceMs = now;
            else if (now - groundNearSinceMs >= 1600L) markSure(now - 1600L);
        } else {
            groundNearSinceMs = -1L;
        }
        lastMoveSentMs = now;
    }

    private boolean realBlocksAround(double x, double y, double z) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int bx = MathHelper.floor(x - 0.3625); bx <= MathHelper.floor(x + 0.3625); bx++) {
            for (int by = MathHelper.floor(y - 0.6125); by <= MathHelper.floor(y + 1.8625); by++) {
                for (int bz = MathHelper.floor(z - 0.3625); bz <= MathHelper.floor(z + 0.3625); bz++) {
                    if (!mc.world.getBlockState(pos.set(bx, by, bz)).isAir()) return true;
                }
            }
        }
        return false;
    }

    private boolean realGroundWithin(double x, double y, double z, double depth) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int bx = MathHelper.floor(x - 0.3); bx <= MathHelper.floor(x + 0.3); bx++) {
            for (int bz = MathHelper.floor(z - 0.3); bz <= MathHelper.floor(z + 0.3); bz++) {
                for (int by = MathHelper.floor(y); by >= MathHelper.floor(y - depth - 1.0); by--) {
                    pos.set(bx, by, bz);
                    var state = mc.world.getBlockState(pos);
                    if (state.isAir()) continue;
                    var shape = state.getCollisionShape(mc.world, pos);
                    if (shape.isEmpty()) continue;
                    double top = by + shape.getMax(Direction.Axis.Y);
                    if (top <= y + 1.0E-6 && top >= y - depth) return true;
                }
            }
        }
        return false;
    }

    private boolean antiFloatDue() {
        long now = System.currentTimeMillis();
        return sentFloating ? ticksSinceSure(now) >= DUE_TICKS
                : dipStarted && sentDipRun == 1 && now - lastMoveSentMs < 100L;
    }

    private boolean pushReady(long leadMs) {
        return ticks - lastPushTick >= MIN_PUSH_TICKS
                && System.currentTimeMillis() - lastPushMs >= MIN_PUSH_MS - leadMs
                && ticks - lastSetbackTick > (setbackStreak >= 3 ? 40 : 3)
                && ticks != hoverDropTick
                && chunksAhead();
    }

    private boolean chunksAhead() {
        if (mc.player == null || mc.world == null) return false;
        Vec3d v = mc.player.getVelocity();
        double len = v.horizontalLength();
        double ahead = MathHelper.clamp(len * 16.0, 24.0, 48.0);
        if (!chunkLoadedAt(mc.player.getX(), mc.player.getZ())) return false;
        if (len <= 0.001) return true;
        double ux = v.x / len, uz = v.z / len;
        return chunkLoadedAt(mc.player.getX() + ux * ahead * 0.5, mc.player.getZ() + uz * ahead * 0.5)
                && chunkLoadedAt(mc.player.getX() + ux * ahead, mc.player.getZ() + uz * ahead);
    }

    private boolean chunkLoadedAt(double x, double z) {
        return mc.world.getChunkManager().isChunkLoaded(MathHelper.floor(x) >> 4, MathHelper.floor(z) >> 4);
    }

    private double speedCap() {
        return maxSpeed.getValue() >= NO_LIMIT ? Double.POSITIVE_INFINITY : maxSpeed.getValue() / 20.0;
    }

    private boolean underCap(double hs) {
        return hs <= speedCap() + 1.0E-6;
    }

    private boolean paperWindowOk(long aheadMs) {
        long since = System.currentTimeMillis() + aheadMs - windowStart;
        return since < 220L || since >= 420L;
    }

    private static boolean inWaterBand(double y) {
        double over = y - Math.floor(y - 1.889);
        return over >= 1.895 && over < 2.09;
    }

    private boolean levelLookClear() {
        Vec3d eye = mc.player.getEyePos();
        Vec3d end = eye.add(Vec3d.fromPolar(lockedPitch, lockedYaw).multiply(6.0));
        var hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS;
    }

    private double vyStar(double y) {
        if (highwayFly.getValue() && highwayCorridorValid) {
            double maxUp = Math.max(0.0, (safeMaxY - y) * 0.45);
            double maxDown = Math.max(0.0, (y - safeMinY) * 0.45);
            double desired = climbing > 0 ? 0.28 : (climbing < 0 ? -0.28 : MathHelper.clamp((target - y) * 0.45, -0.28, 0.28));
            return MathHelper.clamp(desired, -maxDown, maxUp);
        }
        if (climbing > 0) return 0.6;
        if (climbing < 0) return -0.8;
        double e = target - y;
        return e >= 0.0 ? Math.min(0.6, Math.min(Math.sqrt(0.12 * e), 0.5 * e))
                : -Math.min(0.8, Math.min(Math.sqrt(0.5 * -e), 0.5 * -e));
    }

    private double cost(double vx, double vy, double vz, boolean vertical) {
        double sp = Math.hypot(tvx, tvz);
        double ex = tvx - vx, ez = tvz - vz;
        double along, across;
        if (sp > 1.0E-9) {
            double ux = tvx / sp, uz = tvz / sp;
            along = ex * ux + ez * uz;
            across = -ex * uz + ez * ux;
        } else {
            along = Math.hypot(ex, ez);
            across = 0.0;
        }
        double slow = Math.max(0.0, 1.5 - Math.hypot(vx, vz));
        double c = 4.0 * across * across + (along > 0.0 ? 1.5 * along * along : 0.0) + 50.0 * slow * slow;
        return vertical ? c + 4.0 * (tvy - vy) * (tvy - vy) : c;
    }

    private float glideYaw(double vx, double vz) {
        double hs = Math.hypot(vx, vz);
        double floor = hs * 0.96;
        float best = 0.0F;
        double bestCost = Double.MAX_VALUE;
        for (int pass = 0; pass < 2; pass++) {
            float from = pass == 0 ? 0.0F : best - 1.0F;
            float step = pass == 0 ? 1.0F : 0.05F;
            int count = pass == 0 ? 360 : 41;
            for (int i = 0; i < count; i++) {
                float yaw = from + i * step;
                double r = Math.toRadians(yaw);
                double nx = 0.99 * (0.9 * vx + 0.1 * hs * -Math.sin(r));
                double nz = 0.99 * (0.9 * vz + 0.1 * hs * Math.cos(r));
                if (Math.hypot(nx, nz) < floor - 1.0E-9) continue;
                double c = cost(nx, 0.0, nz, false);
                if (c < bestCost) {
                    bestCost = c;
                    best = yaw;
                }
            }
        }
        return best;
    }

    private float pitchFor(double vx, double vy, double vz, float yaw, double want) {
        boolean guardCorridor = highwayFly.getValue() && highwayCorridorValid && mc.player != null;
        double curY = guardCorridor ? mc.player.getY() : 0.0;
        int steps = guardCorridor ? 280 : 600;
        float minPitch = guardCorridor ? -35.0F : -60.0F;
        float best = 0.0F;
        double bestErr = Double.MAX_VALUE;
        for (int i = 0; i <= steps; i++) {
            float pitch = minPitch + i * 0.25F;
            glide(vx, vy, vz, yaw, pitch, gv2);
            double err = (gv2[1] - want) * (gv2[1] - want) + 1.0E-7 * Math.abs(pitch);
            if (guardCorridor) {
                double y1 = curY + gv2[1];
                if (y1 < safeMinY) {
                    err += 1000.0 + (safeMinY - y1) * 100.0;
                } else if (y1 > safeMaxY) {
                    err += 1000.0 + (y1 - safeMaxY) * 100.0;
                }
            }
            if (err < bestErr) {
                bestErr = err;
                best = pitch;
            }
        }
        return best;
    }

    private double bestPush(double vx, double vy, double vz, boolean up, double baseY, float steerYaw) {
        boolean hwGuard = highwayFly.getValue() && highwayCorridorValid;
        float[] pitches = hwGuard ? HIGHWAY_PUSH_PITCHES : PUSH_PITCHES;
        double bestCost = Double.MAX_VALUE;
        for (float pitch : pitches) {
            if (!hwGuard && pitch < -3.0F && !up) continue;
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1 && pitch != bestPitch) break;
                float from = pass == 0 ? (hwGuard ? steerYaw - 15.0F : 0.0F) : bestYaw - 1.0F;
                float step = pass == 0 ? 1.0F : 0.1F;
                int count = pass == 0 ? (hwGuard ? 31 : 360) : 21;
                for (int i = 0; i < count; i++) {
                    float yaw = from + i * step;
                    glide(vx + pushX(yaw, pitch), vy + pushY(pitch), vz + pushZ(yaw, pitch), yaw, pitch, gv2);
                    if (gv2[1] < -0.8) continue;
                    if (hwGuard) {
                        double y1 = baseY + gv2[1];
                        if (y1 < safeMinY || y1 > safeMaxY) continue;
                        glide(gv2[0], gv2[1], gv2[2], yaw, 0.0F, gv);
                        double y2 = y1 + gv[1];
                        if (y2 < safeMinY - 0.05 || y2 > safeMaxY + 0.05) continue;
                    }
                    double c = cost(gv2[0], gv2[1], gv2[2], true);
                    if (c < bestCost) {
                        bestCost = c;
                        bestYaw = yaw;
                        bestPitch = pitch;
                    }
                }
            }
        }
        return bestCost;
    }

    private double pushX(float yaw, float pitch) {
        return -Math.sin(Math.toRadians(yaw)) * Math.cos(Math.toRadians(pitch)) * pushStrength;
    }

    private double pushY(float pitch) {
        return -Math.sin(Math.toRadians(pitch)) * pushStrength;
    }

    private double pushZ(float yaw, float pitch) {
        return Math.cos(Math.toRadians(yaw)) * Math.cos(Math.toRadians(pitch)) * pushStrength;
    }

    private float bandSeekPitch(Vec3d m, double y, float yaw) {
        if (highwayFly.getValue() && highwayCorridorValid) {
            double clampedY2 = MathHelper.clamp(corridorFloorTop + 0.995, safeMinY, safeMaxY);
            double want = (clampedY2 - y + 0.0784) / 1.98;
            float pitch = pitchFor(m.x, m.y, m.z, yaw, want);
            glide(m.x, m.y, m.z, yaw, pitch, gv2);
            return Math.abs(gv2[1] - want) < 0.04 ? pitch : Float.NaN;
        }
        float best = Float.NaN;
        double bestOff = Double.MAX_VALUE;
        for (int k = MathHelper.floor(y) - 3; k <= MathHelper.floor(y) + 4; k++) {
            double want = (k + 0.995 - y + 0.0784) / 1.98;
            if (Math.abs(want - tvy) >= bestOff) continue;
            float pitch = pitchFor(m.x, m.y, m.z, yaw, want);
            glide(m.x, m.y, m.z, yaw, pitch, gv2);
            if (Math.abs(gv2[1] - want) < 0.04) {
                bestOff = Math.abs(want - tvy);
                best = pitch;
            }
        }
        return best;
    }

    private void initHighwayState() {
        highwayFloorY = detectFloorY();
        HighwayDetector.Highway choice = highway.getValue();
        if (choice == HighwayDetector.Highway.AUTO) {
            HighwayDetector.Highway detected = HighwayDetector.detect(mc, 20, highwayFloorY + 1);
            highwayYaw = detected != HighwayDetector.Highway.NONE
                    ? detected.yaw
                    : HighwayDetector.nearestAxisYaw(mc.player.getYaw());
        } else if (choice.isAxis()) {
            highwayYaw = choice.yaw;
        } else {
            highwayYaw = HighwayDetector.nearestAxisYaw(mc.player.getYaw());
        }
        highwayOriginX = mc.player.getX();
        highwayOriginZ = mc.player.getZ();
        if (highwayFly.getValue()) {
            updateHighwayCorridor();
        }
    }

    private int detectFloorY() {
        int feetY = MathHelper.floor(mc.player.getY());
        int px = MathHelper.floor(mc.player.getX());
        int pz = MathHelper.floor(mc.player.getZ());
        for (int dy = 1; dy <= 6; dy++) {
            BlockPos check = new BlockPos(px, feetY - dy, pz);
            if (!mc.world.getBlockState(check).getCollisionShape(mc.world, check).isEmpty()) {
                return check.getY();
            }
        }
        return feetY - 1;
    }

    private void updateHighwayCorridor() {
        if (mc.player == null || mc.world == null) {
            highwayCorridorValid = false;
            return;
        }
        double rad = Math.toRadians(highwayYaw);
        double dirX = -Math.sin(rad);
        double dirZ = Math.cos(rad);
        int baseX = MathHelper.floor(mc.player.getX());
        int baseZ = MathHelper.floor(mc.player.getZ());

        int floorY = Integer.MIN_VALUE;
        for (int ahead : new int[]{0, 2}) {
            int cx = MathHelper.floor(mc.player.getX() + dirX * ahead);
            int cz = MathHelper.floor(mc.player.getZ() + dirZ * ahead);
            for (int y = highwayFloorY + 2; y >= highwayFloorY - 2; y--) {
                BlockPos pos = new BlockPos(cx, y, cz);
                if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) {
                    floorY = Math.max(floorY, y);
                    break;
                }
            }
        }
        if (floorY != Integer.MIN_VALUE && Math.abs(floorY - highwayFloorY) <= 2) {
            highwayFloorY = floorY;
        }

        corridorFloorTop = highwayFloorY + 1.0;
        int minRoofY = Integer.MAX_VALUE;
        int maxProbeRoof = highwayFloorY + tunnelHeight.getValue() + 1;
        for (int ahead = 0; ahead <= 3; ahead++) {
            int cx = ahead == 0 ? baseX : MathHelper.floor(mc.player.getX() + dirX * ahead);
            int cz = ahead == 0 ? baseZ : MathHelper.floor(mc.player.getZ() + dirZ * ahead);
            for (int y = highwayFloorY + 2; y <= maxProbeRoof; y++) {
                BlockPos pos = new BlockPos(cx, y, cz);
                if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) {
                    minRoofY = Math.min(minRoofY, y);
                    break;
                }
            }
        }

        double maxCorridorRoof = corridorFloorTop + tunnelHeight.getValue();
        corridorRoofBottom = minRoofY == Integer.MAX_VALUE ? maxCorridorRoof : Math.min(minRoofY, maxCorridorRoof);
        safeMinY = corridorFloorTop + 0.25;
        safeMaxY = Math.max(safeMinY + 0.25, corridorRoofBottom - 0.6 - 0.20);
        highwayCorridorValid = true;
    }

    private double computeHighwayTargetY() {
        if (!highwayCorridorValid) return mc.player.getY();
        return MathHelper.clamp(corridorFloorTop + 0.99, safeMinY, safeMaxY);
    }

    private float computeHighwayYawCorrection() {
        if (!autoCenter.getValue() || mc.player == null || mc.world == null) return 0.0F;
        double rad = Math.toRadians(highwayYaw);
        double dirX = -Math.sin(rad);
        double dirZ = Math.cos(rad);
        double rightX = -dirZ;
        double rightZ = dirX;

        int probeY = MathHelper.floor(corridorFloorTop) + 1;
        double leftWallDist = probeWallDistance(-rightX, -rightZ, probeY);
        double rightWallDist = probeWallDistance(rightX, rightZ, probeY);

        double px = mc.player.getX();
        double pz = mc.player.getZ();
        double latErr;
        if (leftWallDist > 0.0 && rightWallDist > 0.0 && (leftWallDist + rightWallDist) <= 10.0) {
            latErr = (rightWallDist - leftWallDist) * 0.5;
            highwayOriginX = px + rightX * latErr;
            highwayOriginZ = pz + rightZ * latErr;
        } else {
            latErr = (highwayOriginX - px) * rightX + (highwayOriginZ - pz) * rightZ;
        }

        Vec3d v = mc.player.getVelocity();
        double vLat = v.x * rightX + v.z * rightZ;
        if (Math.abs(latErr) < 0.06 && Math.abs(vLat) < 0.02) return 0.0F;
        return MathHelper.clamp((float) (latErr * 18.0 - vLat * 22.0), -18.0F, 18.0F);
    }

    private double probeWallDistance(double unitX, double unitZ, int y) {
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (double d = 0.5; d <= 6.0; d += 0.25) {
            pos.set(MathHelper.floor(px + unitX * d), y, MathHelper.floor(pz + unitZ * d));
            if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) {
                return d;
            }
        }
        return -1.0;
    }

    private boolean isHighwayBlockedAhead() {
        if (mc.player == null || mc.world == null) return false;
        double rad = Math.toRadians(highwayYaw);
        double dirX = -Math.sin(rad);
        double dirZ = Math.cos(rad);
        int baseY = MathHelper.floor(corridorFloorTop);
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int step = 1; step <= 3; step++) {
            int cx = MathHelper.floor(mc.player.getX() + dirX * step);
            int cz = MathHelper.floor(mc.player.getZ() + dirZ * step);
            for (int dy = 0; dy <= 1; dy++) {
                pos.set(cx, baseY + dy, cz);
                if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void glide(double vx, double vy, double vz, float yaw, float pitch, double[] out) {
        double pr = Math.toRadians(pitch);
        double yr = Math.toRadians(yaw);
        double lx = -Math.sin(yr) * Math.cos(pr);
        double lz = Math.cos(yr) * Math.cos(pr);
        double hl = Math.sqrt(lx * lx + lz * lz);
        double hs = Math.sqrt(vx * vx + vz * vz);
        double cp = Math.cos(pr) * Math.cos(pr);
        vy += 0.08 * (-1.0 + cp * 0.75);
        if (vy < 0.0 && hl > 0.0) {
            double d = vy * -0.1 * cp;
            vx += lx * d / hl;
            vy += d;
            vz += lz * d / hl;
        }
        if (pr < 0.0 && hl > 0.0) {
            double d = hs * -Math.sin(pr) * 0.04;
            vx -= lx * d / hl;
            vy += d * 3.2;
            vz -= lz * d / hl;
        }
        if (hl > 0.0) {
            vx += (lx / hl * hs - vx) * 0.1;
            vz += (lz / hl * hs - vz) * 0.1;
        }
        out[0] = vx * 0.99;
        out[1] = vy * 0.98;
        out[2] = vz * 0.99;
    }

    private static Vec3d glideStep(Vec3d v, float yaw, float pitch) {
        double pr = Math.toRadians(pitch);
        Vec3d look = Vec3d.fromPolar(pitch, yaw);
        double hl = Math.sqrt(look.x * look.x + look.z * look.z);
        double hs = v.horizontalLength();
        double cp = Math.cos(pr);
        cp = cp * cp * Math.min(1.0, look.length() / 0.4);
        v = v.add(0.0, 0.08 * (-1.0 + cp * 0.75), 0.0);
        if (v.y < 0.0 && hl > 0.0) {
            double d = v.y * -0.1 * cp;
            v = v.add(look.x * d / hl, d, look.z * d / hl);
        }
        if (pr < 0.0 && hl > 0.0) {
            double d = hs * -Math.sin(pr) * 0.04;
            v = v.add(-look.x * d / hl, d * 3.2, -look.z * d / hl);
        }
        if (hl > 0.0) v = v.add((look.x / hl * hs - v.x) * 0.1, 0.0, (look.z / hl * hs - v.z) * 0.1);
        return v.multiply(0.99, 0.98, 0.99);
    }

    private boolean pushPathClear(Vec3d v, float yaw, float pitch) {
        Vec3d after = v.add(pushVector(yaw, pitch, riptideBoost() / 20.0));
        double len = after.length();
        if (len < 0.001) return true;
        Vec3d dir = after.multiply(1.0 / len);
        var box = mc.player.getBoundingBox();
        double cx = (box.minX + box.maxX) / 2.0;
        double cz = (box.minZ + box.maxZ) / 2.0;
        for (double fy : new double[]{box.minY + 0.05, box.maxY - 0.05}) {
            Vec3d from = new Vec3d(cx, fy, cz);
            var hit = mc.world.raycast(new RaycastContext(from, from.add(dir.multiply(len * 20.0 + 4.0)),
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS) return false;
        }
        return true;
    }

    private static Vec3d pushVector(float yaw, float pitch, double strength) {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        return new Vec3d(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)).multiply(strength);
    }

    private record Hotbar(int trident, int bucket, int useItem, int block) {}
}
