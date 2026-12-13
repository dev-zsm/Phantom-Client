package com.phantom.modules.impl.misc;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.mixin.network.PlayerPositionLookAccessor;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.entity.EntityPosition;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;

/**
 * NoRotate (ported from Mio): server teleports keep your own yaw / pitch instead of snapping your view.
 * InBlocks also stops sending movement while you stand still phased inside a block.
 */
public class NoRotateModule extends Module {
    public static NoRotateModule INSTANCE;

    private final Setting<Boolean> inBlocks = bool("InBlocks", false);
    private final Setting<Boolean> stopInWebs = bool("StopInWebs", true);

    public NoRotateModule() {
        super("NoRotate", "Cancels the rotations server sets for you.", Category.MISC);
        INSTANCE = this;
        stopInWebs.setVisibility(v -> inBlocks.getValue());
    }

    /** Called on the main thread before the client applies a server teleport (MixinClientPlayNetworkHandler). */
    public void editTeleport(PlayerPositionLookS2CPacket packet) {
        if (!isEnabled() || nullCheck() || mc.isInSingleplayer() || mc.player.isHoldingOntoLadder()) return;
        if (mc.player.age <= 5) return; // joining / respawning: let the server place the view
        EntityPosition change = packet.change();
        // relative rotation: add nothing; absolute rotation: set what we already have
        float yaw = packet.relatives().contains(PositionFlag.Y_ROT) ? 0.0F : mc.player.getYaw();
        float pitch = packet.relatives().contains(PositionFlag.X_ROT) ? 0.0F : mc.player.getPitch();
        ((PlayerPositionLookAccessor) (Object) packet).phantom$setChange(new EntityPosition(change.position(), change.deltaMovement(), yaw, pitch));
    }

    @Subscribe
    private void onPacketSend(PacketEvent.Send event) {
        if (!inBlocks.getValue() || nullCheck() || !(event.getPacket() instanceof PlayerMoveC2SPacket packet)) return;
        // a look-only packet carries no position, so it can't get us pushed out: keep silent rotations working
        if (packet instanceof PlayerMoveC2SPacket.LookAndOnGround) return;
        if (isMoving() || mc.player.isHoldingOntoLadder()) return;
        if (stopInWebs.getValue() && inWeb()) return;

        BlockPos pos = mc.player.getBlockPos();
        BlockState state = mc.world.getBlockState(pos);
        if (state.getBlock() instanceof FallingBlock) return;
        VoxelShape shape = state.getCollisionShape(mc.world, BlockPos.ORIGIN);
        if (shape.isEmpty() || mc.player.getY() - Math.floor(mc.player.getY()) >= shape.getBoundingBox().maxY) return;
        if (shape.getBoundingBox().offset(pos).intersects(mc.player.getBoundingBox().expand(-0.05))) event.cancel();
    }

    private boolean isMoving() {
        return mc.player.input.getMovementInput().lengthSquared() > 0.0F || mc.player.input.playerInput.jump();
    }

    private boolean inWeb() {
        return BlockPos.stream(mc.player.getBoundingBox()).anyMatch(p -> mc.world.getBlockState(p).isOf(Blocks.COBWEB));
    }
}
