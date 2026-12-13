package com.phantom.addon.christmasgift.modules.mace;

import com.phantom.addon.christmasgift.util.GameLeftEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;

import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.math.MathHelper;
import com.phantom.addon.christmasgift.modules.Disabler;

import static com.phantom.util.traits.Util.mc;

/**
 * Tracks Grim timer balance, server-side fall distance, and native packet suppression for {@link com.phantom.addon.christmasgift.modules.MaceKill}.
 */
public final class MaceFlightController {
    private static final int PAPER_CAP = 220;
    private static final long TICK_NS = 50_000_000L;
    private static final MaceFlightController INSTANCE = new MaceFlightController();

    private int paperBankedPackets;
    private int tickMovePacketCount;
    private boolean suppressNativeSendThisTick;
    private boolean lastSentOnGround;
    private double serverFallDistance;
    private double lastSentY = Double.NaN;
    private long lastMoveSendNs = Long.MIN_VALUE;
    private long grimTimerBalanceNs = Long.MIN_VALUE;
    private long grimLastMoveClockNs = Long.MIN_VALUE;
    private boolean grimMovedSincePong;
    private boolean sendingBurst;
    private boolean wasFlying;
    private int trackedServerSlot = -1;

    private MaceFlightController() {}

    public static void init() {
        com.phantom.util.traits.Util.EVENT_BUS.register(INSTANCE);
    }

    public static int maxBurstPacketCapacity(boolean grimCap) {
        return grimCap ? 21 : PAPER_CAP;
    }

    public static int bankedExtraPackets(boolean grimCap) {
        MaceFlightController c = INSTANCE;
        if (!grimCap) return Math.max(0, c.paperBankedPackets);
        long now = System.nanoTime();
        long floor = c.grimTimerFloorNs(now);
        long balance = c.grimTimerBalanceNs == Long.MIN_VALUE ? floor : Math.max(c.grimTimerBalanceNs, floor);
        long ticks = (now - balance) / TICK_NS - 1L;
        return (int) Math.max(0L, Math.min(20L, Math.min(ticks, c.paperBankedPackets)));
    }

    public static boolean holdTickForCharge(boolean grimCap) {
        if (!Disabler.isActivelyFlying()) return false;
        Disabler.submitAutoMaceMove(0.0, 0.0, 0.0);
        INSTANCE.suppressNativeSendThisTick = true;
        return true;
    }

    public static boolean lastSentOnGroundState() {
        return !Disabler.isModuleEnabled() || INSTANCE.lastSentOnGround;
    }

    public static double currentServerFallDistance() {
        return INSTANCE.serverFallDistance;
    }

    public static void onMaceSmashResetFall() {
        if (INSTANCE.serverFallDistance > 1.5) INSTANCE.serverFallDistance = 0.0;
    }

    public static void suppressNativeMovementThisTick() {
        INSTANCE.suppressNativeSendThisTick = true;
    }

    public static int currentServerSlot() {
        if (INSTANCE.trackedServerSlot >= 0) return INSTANCE.trackedServerSlot;
        return mc.player != null ? mc.player.getInventory().getSelectedSlot() : -1;
    }

    public static void onWirePongSent() {
        if (INSTANCE.grimMovedSincePong) {
            INSTANCE.grimLastMoveClockNs = System.nanoTime();
            INSTANCE.grimMovedSincePong = false;
        }
    }

    public static void sendBurstPacket(Packet<?> packet) {
        if (mc.getNetworkHandler() == null) return;
        INSTANCE.sendingBurst = true;
        try {
            mc.getNetworkHandler().sendPacket(packet);
        } finally {
            INSTANCE.sendingBurst = false;
        }
    }

    public static void onSentMovePacket(PlayerMoveC2SPacket move) {
        INSTANCE.recordSentMove(move);
    }

    private long grimTimerFloorNs(long now) {
        long base;
        if (grimMovedSincePong) {
            long since = lastMoveSendNs == Long.MIN_VALUE ? 0L : now - lastMoveSendNs;
            if (since <= 120_000_000L) {
                base = now;
            } else {
                base = Math.max(lastMoveSendNs + 60_000_000L, now - 950_000_000L);
            }
        } else {
            long clock = grimLastMoveClockNs == Long.MIN_VALUE ? now : grimLastMoveClockNs;
            base = Math.max(clock, now - 950_000_000L);
        }
        return base - 100_000_000L;
    }

    private void reset() {
        paperBankedPackets = 0;
        tickMovePacketCount = 0;
        suppressNativeSendThisTick = false;
        lastSentOnGround = false;
        serverFallDistance = 0.0;
        lastSentY = Double.NaN;
        lastMoveSendNs = Long.MIN_VALUE;
        grimTimerBalanceNs = Long.MIN_VALUE;
        grimLastMoveClockNs = Long.MIN_VALUE;
        grimMovedSincePong = false;
    }

    public static void onPlayerPreTick() {
        INSTANCE.tickPre();
    }

    private void tickPre() {
        boolean flying = Disabler.isActivelyFlying();
        if (!flying && wasFlying) reset();
        wasFlying = flying;
        paperBankedPackets = MathHelper.clamp(paperBankedPackets + 1 - tickMovePacketCount, 0, PAPER_CAP);
        tickMovePacketCount = 0;
        suppressNativeSendThisTick = false;
    }

    @Subscribe(priority = 200)
    private void onPacketSend(PacketEvent.Send event) {
        if (!mc.isOnThread() || sendingBurst || !(event.getPacket() instanceof PlayerMoveC2SPacket)) return;
        if (suppressNativeSendThisTick) {
            suppressNativeSendThisTick = false;
            event.cancel();
        }
    }

    @Subscribe(priority = -300)
    private void onPacketSent(PacketEvent.Sent event) {
        if (!mc.isOnThread()) return;
        if (event.getPacket() instanceof UpdateSelectedSlotC2SPacket carry) {
            trackedServerSlot = carry.getSelectedSlot();
            return;
        }
        if (sendingBurst || !(event.getPacket() instanceof PlayerMoveC2SPacket move)) return;
        recordSentMove(move);
    }

    @Subscribe
    private void onGameLeft(GameLeftEvent event) {
        trackedServerSlot = -1;
        wasFlying = false;
        reset();
    }

    private void recordSentMove(PlayerMoveC2SPacket move) {
        long now = System.nanoTime();
        long floor = grimTimerFloorNs(now);
        if (grimTimerBalanceNs == Long.MIN_VALUE) grimTimerBalanceNs = floor;
        lastMoveSendNs = now;
        grimMovedSincePong = true;
        grimTimerBalanceNs = Math.max(grimTimerBalanceNs + TICK_NS, floor);
        tickMovePacketCount++;
        lastSentOnGround = move.isOnGround();
        double y = move.getY(lastSentY);
        if (move.isOnGround()) {
            serverFallDistance = 0.0;
        } else if (!Double.isNaN(lastSentY) && y < lastSentY) {
            serverFallDistance -= (float) (y - lastSentY);
        }
        lastSentY = y;
    }
}
