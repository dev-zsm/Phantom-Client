package com.phantom.modules.impl.movement;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.mixin.network.BundlePacketAccessor;
import com.phantom.mixin.network.ExplosionPacketAccessor;
import com.phantom.mixin.network.EntityVelocityUpdateAccessor;

public class VelocityModule
extends Module {
    public final Setting<Mode> mode = this.mode("Mode", Mode.WALLS);
    public final Setting<Double> horizontalPercent = this.num("Horizontal", 0.0, 0.0, 100.0);
    public final Setting<Double> verticalPercent = this.num("Vertical", 0.0, 0.0, 100.0);
    public final Setting<Boolean> concealMotion = this.bool("Conceal", false);
    public final Setting<Boolean> cancel = this.bool("Cancel", false);
    public final Setting<Boolean> onlyOnGround = this.bool("OnlyOnGround", false);
    public final Setting<Boolean> entity = this.bool("Entity", true);
    public final Setting<Boolean> block = this.bool("Block", true);
    public final Setting<Boolean> liquid = this.bool("Liquid", true);
    public final Setting<Boolean> fishingRod = this.bool("FishingRod", false);
    public final Setting<Boolean> onlyPhased = this.bool("OnlyPhased", false);
    public final Setting<Boolean> onlyWhenHeadCovered = this.bool("OnlyCoveredHead", false);
    private boolean pendingConcealment = false;
    private boolean pendingVelocity = false;
    private long lastSetbackMs = 0L;

    public VelocityModule() {
        super("Velocity", "Packet-level velocity: scales/cancels knockback, explosions, and pushes.", Module.Category.MOVEMENT);
        this.horizontalPercent.setVisibility(v -> this.cancel.getValue() == false);
        this.verticalPercent.setVisibility(v -> this.cancel.getValue() == false);
        this.onlyPhased.setVisibility(v -> this.mode.getValue() == Mode.GRIM);
        this.onlyWhenHeadCovered.setVisibility(v -> this.mode.getValue() == Mode.GRIM);
    }

    @Override
    public void onEnable() {
        this.pendingVelocity = false;
    }

    @Override
    public void onDisable() {
        if (!this.pendingVelocity) {
            return;
        }
        if (this.mode.getValue() == Mode.GRIM) {
            this.sendRotationFix();
        }
        this.pendingVelocity = false;
        this.pendingConcealment = false;
    }

    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (!this.pendingVelocity) {
            return;
        }
        if (this.mode.getValue() == Mode.GRIM) {
            this.sendRotationFix();
        }
        this.pendingVelocity = false;
        this.pendingConcealment = false;
    }

    @Subscribe
    private void onPacketReceive(PacketEvent.Receive event) {
        EntityStatusS2CPacket status;
        if (VelocityModule.mc.player == null || VelocityModule.mc.world == null) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (packet instanceof PlayerPositionLookS2CPacket) {
            this.lastSetbackMs = System.currentTimeMillis();
            if (this.concealMotion.getValue().booleanValue()) {
                this.pendingConcealment = true;
            }
        }
        if (packet instanceof EntityVelocityUpdateS2CPacket) {
            EntityVelocityUpdateS2CPacket vel = (EntityVelocityUpdateS2CPacket)packet;
            this.handleVelocityPacket(event, vel);
        } else if (packet instanceof ExplosionS2CPacket) {
            ExplosionS2CPacket explosion = (ExplosionS2CPacket)packet;
            this.handleExplosionPacket(event, explosion);
        } else if (packet instanceof BundleS2CPacket) {
            BundleS2CPacket bundle = (BundleS2CPacket)packet;
            this.handleBundlePacket(event, bundle);
        } else if (packet instanceof EntityStatusS2CPacket && (status = (EntityStatusS2CPacket)packet).getStatus() == 31 && this.fishingRod.getValue().booleanValue()) {
            this.handleFishHookPacket(event, status);
        }
    }

    private void handleVelocityPacket(PacketEvent.Receive event, EntityVelocityUpdateS2CPacket packet) {
        EntityVelocityUpdateAccessor acc = (EntityVelocityUpdateAccessor)packet;
        if (acc.phantom$getId() != VelocityModule.mc.player.getId()) {
            return;
        }
        Vec3d m = acc.phantom$getVelocity();
        if (this.pendingConcealment && m.x == 0.0 && m.y == 0.0 && m.z == 0.0) {
            this.pendingConcealment = false;
            return;
        }
        switch (this.mode.getValue().ordinal()) {
            case 0: {
                this.processVelocityVanilla(event, packet);
                break;
            }
            case 1: {
                this.processVelocityWalls(event, packet);
                break;
            }
            case 2: {
                this.processVelocityGrim(event, packet);
            }
        }
    }

    private void processVelocityVanilla(PacketEvent.Receive event, EntityVelocityUpdateS2CPacket packet) {
        if (this.cancel.getValue().booleanValue()) {
            event.cancel();
            return;
        }
        this.scaleVelocityPacket(packet);
    }

    private void processVelocityWalls(PacketEvent.Receive event, EntityVelocityUpdateS2CPacket packet) {
        if (!this.isPhased() || this.onlyOnGround.getValue().booleanValue() && !VelocityModule.mc.player.isOnGround()) {
            return;
        }
        if (this.cancel.getValue().booleanValue()) {
            event.cancel();
            return;
        }
        this.scaleVelocityPacket(packet);
    }

    private void processVelocityGrim(PacketEvent.Receive event, EntityVelocityUpdateS2CPacket packet) {
        if (!this.elapsedSinceSetback(100L)) {
            return;
        }
        if (this.onlyPhased.getValue().booleanValue() && !this.isPhased()) {
            return;
        }
        if (this.onlyWhenHeadCovered.getValue().booleanValue() && this.headUncovered()) {
            return;
        }
        if (this.cancel.getValue().booleanValue()) {
            event.cancel();
            this.pendingVelocity = true;
            return;
        }
        this.scaleVelocityPacket(packet);
        this.pendingVelocity = true;
    }

    private void scaleVelocityPacket(EntityVelocityUpdateS2CPacket packet) {
        EntityVelocityUpdateAccessor acc = (EntityVelocityUpdateAccessor)packet;
        Vec3d v = acc.phantom$getVelocity();
        acc.phantom$setVelocity(new Vec3d(v.x * (this.horizontalPercent.getValue() / 100.0), v.y * (this.verticalPercent.getValue() / 100.0), v.z * (this.horizontalPercent.getValue() / 100.0)));
    }

    private void handleExplosionPacket(PacketEvent.Receive event, ExplosionS2CPacket packet) {
        switch (this.mode.getValue().ordinal()) {
            case 0: {
                this.processExplosionVanilla(event, packet);
                break;
            }
            case 1: {
                this.processExplosionWalls(event, packet);
                break;
            }
            case 2: {
                this.processExplosionGrim(event, packet);
            }
        }
    }

    private void processExplosionVanilla(PacketEvent.Receive event, ExplosionS2CPacket packet) {
        if (this.cancel.getValue().booleanValue()) {
            event.cancel();
            return;
        }
        this.scaleExplosionPacket(packet);
    }

    private void processExplosionWalls(PacketEvent.Receive event, ExplosionS2CPacket packet) {
        if (!this.isPhased()) {
            return;
        }
        if (this.cancel.getValue().booleanValue()) {
            event.cancel();
            return;
        }
        this.scaleExplosionPacket(packet);
    }

    private void processExplosionGrim(PacketEvent.Receive event, ExplosionS2CPacket packet) {
        if (!this.elapsedSinceSetback(100L)) {
            return;
        }
        if (this.onlyPhased.getValue().booleanValue() && !this.isPhased()) {
            return;
        }
        if (this.onlyWhenHeadCovered.getValue().booleanValue() && this.headUncovered()) {
            return;
        }
        if (this.cancel.getValue().booleanValue()) {
            event.cancel();
            this.pendingVelocity = true;
            return;
        }
        this.scaleExplosionPacket(packet);
        this.pendingVelocity = true;
    }

    private void scaleExplosionPacket(ExplosionS2CPacket packet) {
        packet.playerKnockback().ifPresent(original -> {
            Vec3d scaled = new Vec3d(original.x * (this.horizontalPercent.getValue() / 100.0), original.y * (this.verticalPercent.getValue() / 100.0), original.z * (this.horizontalPercent.getValue() / 100.0));
            ((ExplosionPacketAccessor)(Object)packet).phantom$setPlayerKnockback(Optional.of(scaled));
        });
    }

    private void handleBundlePacket(PacketEvent.Receive event, BundleS2CPacket bundle) {
        ArrayList filtered = new ArrayList();
        for (Packet packet : bundle.getPackets()) {
            if (packet instanceof ExplosionS2CPacket) {
                ExplosionS2CPacket exp = (ExplosionS2CPacket)packet;
                this.processBundleExplosion(filtered, exp, event);
                continue;
            }
            if (packet instanceof EntityVelocityUpdateS2CPacket) {
                EntityVelocityUpdateS2CPacket vel = (EntityVelocityUpdateS2CPacket)packet;
                this.processBundleVelocity(filtered, vel, event);
                continue;
            }
            filtered.add(packet);
        }
        ((BundlePacketAccessor)bundle).phantom$setPackets(filtered);
    }

    private void processBundleExplosion(List<Packet<?>> filtered, ExplosionS2CPacket packet, PacketEvent.Receive event) {
        switch (this.mode.getValue().ordinal()) {
            case 0: {
                if (this.cancel.getValue().booleanValue()) {
                    event.cancel();
                    return;
                }
                this.scaleExplosionPacket(packet);
                break;
            }
            case 1: {
                if (!this.isPhased()) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.cancel.getValue().booleanValue()) {
                    event.cancel();
                    return;
                }
                this.scaleExplosionPacket(packet);
                break;
            }
            case 2: {
                if (!this.elapsedSinceSetback(100L)) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.onlyPhased.getValue().booleanValue() && !this.isPhased()) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.onlyWhenHeadCovered.getValue().booleanValue() && this.headUncovered()) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.cancel.getValue().booleanValue()) {
                    event.cancel();
                    return;
                }
                this.pendingVelocity = true;
                return;
            }
        }
        filtered.add((Packet<?>)packet);
    }

    private void processBundleVelocity(List<Packet<?>> filtered, EntityVelocityUpdateS2CPacket packet, PacketEvent.Receive event) {
        EntityVelocityUpdateAccessor acc = (EntityVelocityUpdateAccessor)packet;
        if (acc.phantom$getId() != VelocityModule.mc.player.getId()) {
            filtered.add((Packet<?>)packet);
            return;
        }
        switch (this.mode.getValue().ordinal()) {
            case 0: {
                if (this.cancel.getValue().booleanValue()) {
                    event.cancel();
                    return;
                }
                this.scaleVelocityPacket(packet);
                break;
            }
            case 1: {
                if (!this.isPhased() || this.onlyOnGround.getValue().booleanValue() && !VelocityModule.mc.player.isOnGround()) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.cancel.getValue().booleanValue()) {
                    event.cancel();
                    return;
                }
                this.scaleVelocityPacket(packet);
                break;
            }
            case 2: {
                if (!this.elapsedSinceSetback(100L)) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.onlyPhased.getValue().booleanValue() && !this.isPhased()) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                if (this.onlyWhenHeadCovered.getValue().booleanValue() && this.headUncovered()) {
                    filtered.add((Packet<?>)packet);
                    return;
                }
                this.pendingVelocity = true;
                return;
            }
        }
        filtered.add((Packet<?>)packet);
    }

    private void handleFishHookPacket(PacketEvent.Receive event, EntityStatusS2CPacket status) {
        FishingBobberEntity hook;
        Entity entity = status.getEntity((World)VelocityModule.mc.world);
        if (entity instanceof FishingBobberEntity && (hook = (FishingBobberEntity)entity).getHookedEntity() == VelocityModule.mc.player) {
            event.cancel();
        }
    }

    private void sendRotationFix() {
        if (VelocityModule.mc.player == null || mc.getNetworkHandler() == null || Phantom.ROTATION_MANAGER == null) {
            return;
        }
        float yaw = Phantom.ROTATION_MANAGER.getServerYaw();
        float pitch = Phantom.ROTATION_MANAGER.getServerPitch();
        float f = (float)((Math.random() * 2.0 - 1.0) * (double)0.001f);
        float f2 = MathHelper.clamp((float)(pitch + f), (float)-90.0f, (float)90.0f);
        mc.getNetworkHandler().sendPacket((Packet)new PlayerMoveC2SPacket.Full(VelocityModule.mc.player.getX(), VelocityModule.mc.player.getY(), VelocityModule.mc.player.getZ(), yaw, f2, VelocityModule.mc.player.isOnGround(), VelocityModule.mc.player.horizontalCollision));
    }

    private boolean elapsedSinceSetback(long ms) {
        return System.currentTimeMillis() - this.lastSetbackMs >= ms;
    }

    private boolean isPhased() {
        return VelocityModule.mc.player != null && VelocityModule.mc.world != null && VelocityModule.mc.world.getBlockCollisions((Entity)VelocityModule.mc.player, VelocityModule.mc.player.getBoundingBox()).iterator().hasNext();
    }

    private boolean headUncovered() {
        BlockPos pos = VelocityModule.mc.player.getBlockPos();
        BlockPos target = VelocityModule.mc.player.isCrawling() ? pos.up(1) : pos.up(2);
        return VelocityModule.mc.world.getBlockState(target).isAir();
    }

    public static enum Mode {
        VANILLA,
        WALLS,
        GRIM;

    }
}

