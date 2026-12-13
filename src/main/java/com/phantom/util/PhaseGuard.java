package com.phantom.util;

import com.phantom.Phantom;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.impl.combat.PhaseModule;
import com.phantom.util.traits.Util;
import net.minecraft.block.Blocks;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.BlockPos;

/**
 * Phase AntiRubberband (2b2t): while you are phased inside a block and not trying to move, the client sends
 * nothing that moves or "re-sends" your position:
 * <ul>
 *   <li>the vanilla push out of blocks is skipped (it would walk you out of the block and get you set back),</li>
 *   <li>position packets that do not move you (the once-a-second heartbeat, the extra position packet of silent
 *   rotations) become rotation-only packets, or are dropped when they carry no rotation change,</li>
 * </ul>
 * Pressing a movement key, jumping or sneaking turns it off at once, so you can still walk out. The first ticks after
 * a server teleport (the pearl landing) are left alone so the teleport is acknowledged normally.
 */
public final class PhaseGuard implements Util {
    private static final PhaseGuard INSTANCE = new PhaseGuard();
    private static final int AFTER_TELEPORT_TICKS = 3;

    private static int lastTeleportAge = -100;

    private PhaseGuard() {
    }

    public static void init() {
        EVENT_BUS.register(INSTANCE);
    }

    /** True while the guard holds you in place: setting on, phased, no movement input, not right after a teleport. */
    public static boolean active() {
        if (mc.player == null || mc.world == null || Phantom.MODULE_MANAGER == null) return false;
        PhaseModule phase = Phantom.MODULE_MANAGER.getModuleByClass(PhaseModule.class);
        if (phase == null || !phase.antiRubberband()) return false;
        if (mc.player.getAbilities().flying || mc.player.isSpectator() || mc.player.hasVehicle() || mc.player.isHoldingOntoLadder()) return false;
        if (mc.player.age - lastTeleportAge <= AFTER_TELEPORT_TICKS) return false;
        if (wantsToMove()) return false;
        return phased();
    }

    /** Your hitbox is inside a solid block (cobwebs do not count). */
    public static boolean phased() {
        if (BlockPos.stream(mc.player.getBoundingBox()).anyMatch(p -> mc.world.getBlockState(p).isOf(Blocks.COBWEB))) return false;
        return mc.world.getBlockCollisions(mc.player, mc.player.getBoundingBox().contract(1.0E-3)).iterator().hasNext();
    }

    private static boolean wantsToMove() {
        return mc.player.input.getMovementInput().lengthSquared() > 0.0F
                || mc.player.input.playerInput.jump()
                || mc.player.input.playerInput.sneak();
    }

    @Subscribe
    private void onReceive(PacketEvent.Receive event) {
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket) {
            mc.execute(() -> {
                if (mc.player != null) lastTeleportAge = mc.player.age;
            });
        }
    }

    @Subscribe
    private void onSend(PacketEvent.Send event) {
        if (!(event.getPacket() instanceof PlayerMoveC2SPacket packet) || !packet.changesPosition()) return;
        if (!active()) return;
        // only packets that keep you where you are: crit packets and real moves (different position) go through
        double dx = packet.getX(mc.player.getX()) - mc.player.getX();
        double dy = packet.getY(mc.player.getY()) - mc.player.getY();
        double dz = packet.getZ(mc.player.getZ()) - mc.player.getZ();
        if (dx * dx + dy * dy + dz * dz > 1.0E-8) return;
        event.cancel();
        if (packet.changesLook()) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    packet.getYaw(mc.player.getYaw()), packet.getPitch(mc.player.getPitch()), packet.isOnGround(), packet.horizontalCollision()));
        }
    }
}
