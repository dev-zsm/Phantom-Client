package com.phantom.modules.impl.movement;

import com.phantom.Phantom;
import com.phantom.event.Stage;
import com.phantom.event.impl.entity.player.MoveEvent;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.entity.player.SprintUpdateEvent;
import com.phantom.event.impl.network.AttackEntityEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.RotationManager;
import com.phantom.manager.RotationRequest;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec2f;

/**
 * Sprint, ported from Hachimi / Shoreline:
 * <ul>
 *   <li>Legit: vanilla-like, forward only.</li>
 *   <li>Rage: sprint in every direction (JumpFix keeps the sprint-jump boost going where you move).</li>
 *   <li>RageStrict: direction spoof done right - the RotationManager turns the server-side yaw toward the
 *       direction you move (with the movement fix), and sprint is only kept once the server has that yaw,
 *       so omni-sprint looks like plain forward sprint and the server yaw every other module reads stays true.</li>
 *   <li>Grim: omni-sprint, but never while another module is turning the server yaw away from yours.</li>
 * </ul>
 * Phantom extras kept: Instant (max-speed movement + Boost), Keep (sprint reset on hit), StopInLiquids.
 */
public class SprintModule extends Module {
    public enum Mode {
        LEGIT("Legit"), RAGE("Rage"), RAGE_STRICT("RageStrict"), GRIM("Grim"), INSTANT("Instant");

        private final String name;

        Mode(String name) { this.name = name; }

        @Override
        public String toString() { return name; }
    }

    private static final String ROTATION_ID = "Sprint";
    /** Lowest priority: any combat rotation wins over the sprint direction. */
    private static final int ROTATION_PRIORITY = 1;

    private final Setting<Mode> mode = mode("Mode", Mode.RAGE_STRICT);
    private final Setting<Boolean> jumpFix = bool("JumpFix", true);
    private final Setting<Boolean> forceSprint = bool("ForceSprint", false);
    private final Setting<Boolean> vanillaSlowdown = bool("VanillaSlowdown", true);
    private final Setting<Boolean> boost = bool("Boost", false);
    private final Setting<Float> boostSpeed = num("BoostSpeed", 1.0f, 0.1f, 3.0f);
    private final Setting<Boolean> stopInLiquids = bool("StopInLiquids", false);
    private final Setting<Boolean> keep = bool("Keep", false);

    private long boostStart;
    private long lastLagback;
    private float boostAmount;
    private boolean wasSprinting;

    public SprintModule() {
        super("Sprint", "Automatically sprints", Category.MOVEMENT);
        jumpFix.setVisibility(v -> mode.getValue() == Mode.RAGE || mode.getValue() == Mode.RAGE_STRICT);
        forceSprint.setVisibility(v -> mode.getValue() == Mode.INSTANT);
        vanillaSlowdown.setVisibility(v -> mode.getValue() == Mode.INSTANT);
        boost.setVisibility(v -> mode.getValue() == Mode.INSTANT);
        boostSpeed.setVisibility(v -> mode.getValue() == Mode.INSTANT && boost.getValue());
    }

    @Override
    public void onEnable() {
        boostAmount = 0.0f;
    }

    @Override
    public void onDisable() {
        Phantom.ROTATION_MANAGER.cancel(ROTATION_ID);
        if (!nullCheck() && !mc.options.sprintKey.isPressed()) mc.player.setSprinting(false);
    }

    @Override
    public String getDisplayInfo() {
        return mode.getValue().toString();
    }

    // ------------------------------------------------------------------ Shoreline: rotation (PlayerTickEvent)
    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (nullCheck()) return;
        if (mode.getValue() == Mode.RAGE_STRICT && canSprint()) {
            // sticky + no jitter: held every tick while we move, dropped as soon as we stop
            Phantom.ROTATION_MANAGER.submit(new RotationRequest(ROTATION_ID, ROTATION_PRIORITY,
                    getSprintYaw(mc.player.getYaw()), mc.player.getPitch(), RotationRequest.Mode.MOTION, true, true));
        } else {
            Phantom.ROTATION_MANAGER.cancel(ROTATION_ID);
        }
    }

    // ------------------------------------------------------------------ Shoreline: TickEvent + SprintCancelEvent
    /** Fired after vanilla's own stop-sprinting checks: setting sprint here also undoes vanilla's cancel. */
    @Subscribe
    private void onSprintUpdate(SprintUpdateEvent event) {
        if (nullCheck() || isStopped()) return;
        if (mode.getValue() == Mode.INSTANT) {
            if (forceSprint.getValue()) mc.player.setSprinting(canSprint() && !mc.player.isUsingItem());
            return;
        }
        if (!canSprint()) return;
        if (checkSprintAngle(getSprintYaw(mc.player.getYaw()))) return;
        switch (mode.getValue()) {
            case LEGIT -> {
                if (mc.player.input.hasForwardMovement() && (!mc.player.horizontalCollision || mc.player.collidedSoftly)) {
                    mc.player.setSprinting(true);
                }
            }
            case RAGE, RAGE_STRICT, GRIM -> mc.player.setSprinting(true);
            default -> {
            }
        }
    }

    private boolean canSprint() {
        if (!hasMovementInput()) return false;
        return !mc.player.isSneaking() && !mc.player.hasVehicle() && !mc.player.isGliding()
                && !mc.player.isTouchingWater() && !mc.player.isInLava() && !mc.player.isHoldingOntoLadder()
                && !mc.player.hasStatusEffect(StatusEffects.BLINDNESS)
                && (mc.player.getHungerManager().getFoodLevel() > 6 || mc.player.getAbilities().allowFlying);
    }

    /** True when sprinting now would not match what the server sees (Shoreline checkSprintAngle). */
    private boolean checkSprintAngle(float sprintYaw) {
        RotationManager rotation = Phantom.ROTATION_MANAGER;
        if (mode.getValue() == Mode.RAGE_STRICT) {
            // the yaw this tick's movement packet carries must be our sprint direction
            return !rotation.isRotating() || MathHelper.angleBetween(sprintYaw, rotation.getRotationYaw()) > 1.0f;
        }
        if (mode.getValue() == Mode.GRIM) {
            return rotation.isRotating() && MathHelper.angleBetween(mc.player.getYaw(), rotation.getRotationYaw()) > 1.0f;
        }
        return false;
    }

    /** World yaw of the pressed movement keys (Shoreline getSprintYaw). */
    public float getSprintYaw(float yaw) {
        boolean forward = mc.options.forwardKey.isPressed();
        boolean backward = mc.options.backKey.isPressed();
        boolean left = mc.options.leftKey.isPressed();
        boolean right = mc.options.rightKey.isPressed();
        if (forward && !backward) {
            if (left && !right) yaw -= 45.0f;
            else if (right && !left) yaw += 45.0f;
        } else if (backward && !forward) {
            yaw += 180.0f;
            if (left && !right) yaw += 45.0f;
            else if (right && !left) yaw -= 45.0f;
        } else if (left && !right) {
            yaw -= 90.0f;
        } else if (right && !left) {
            yaw += 90.0f;
        }
        return MathHelper.wrapDegrees(yaw);
    }

    /**
     * Shoreline JumpFix: the sprint-jump boost goes where we move instead of where we look (Rage modes).
     * Returns NaN to keep vanilla's yaw. RageStrict normally jumps with the RotationManager's yaw already.
     */
    public float getJumpYaw(float yaw) {
        if (!isEnabled() || nullCheck() || !jumpFix.getValue()) return Float.NaN;
        if (mode.getValue() != Mode.RAGE && mode.getValue() != Mode.RAGE_STRICT) return Float.NaN;
        Vec2f input = mc.player.input.getMovementInput();
        float forward = Math.signum(input.y);
        float strafe = 90.0f * Math.signum(input.x);
        if (forward != 0.0f) strafe *= forward * 0.5f;
        yaw -= strafe;
        if (forward < 0.0f) yaw -= 180.0f;
        return yaw;
    }

    // ------------------------------------------------------------------ Phantom extras
    @Subscribe
    private void onPacketReceive(PacketEvent.Receive event) {
        if (nullCheck()) return;
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket) {
            boostAmount = 0.0f;
            lastLagback = System.currentTimeMillis();
        } else if (event.getPacket() instanceof ExplosionS2CPacket packet && mode.getValue() == Mode.INSTANT && boost.getValue()
                && hasMovementInput() && System.currentTimeMillis() - lastLagback > 750L
                && packet.center().distanceTo(mc.player.getEntityPos()) <= 6.0) {
            packet.playerKnockback().ifPresent(knockback -> {
                boostStart = System.currentTimeMillis();
                boostAmount = (float) Math.hypot(knockback.x, knockback.z) * boostSpeed.getValue();
            });
        }
    }

    @Subscribe(priority = 1000)
    private void onMove(MoveEvent event) {
        if (nullCheck() || isStopped() || mode.getValue() != Mode.INSTANT || !hasMovementInput()) return;
        if (mc.player.isGliding() || mc.player.getAbilities().flying || mc.player.isTouchingWater() || mc.player.isInLava()
                || mc.player.isSneaking() || mc.player.isInSwimmingPose()) return;

        double speed = baseSpeed();
        if (System.currentTimeMillis() - lastLagback > 500L) speed = Math.max(speed, Math.hypot(event.getX(), event.getZ()));
        if (vanillaSlowdown.getValue()) {
            Block block = mc.world.getBlockState(mc.player.getVelocityAffectingPos()).getBlock();
            if (block == Blocks.SLIME_BLOCK) speed *= 0.7;
            speed *= block.getVelocityMultiplier();
        }
        if (boost.getValue() && System.currentTimeMillis() - boostStart < 500L) speed += boostAmount;

        float moveYaw = (float) Math.toRadians(movementYaw(mc.player.getYaw()));
        event.setX(-MathHelper.sin(moveYaw) * speed);
        event.setZ(MathHelper.cos(moveYaw) * speed);
    }

    @Subscribe
    private void onAttack(AttackEntityEvent event) {
        if (nullCheck() || !keep.getValue()) return;
        if (event.getStage() == Stage.PRE) {
            wasSprinting = mc.player.isSprinting();
            if (wasSprinting) mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
        } else if (wasSprinting) {
            mc.player.setSprinting(true);
            mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_SPRINTING));
        }
    }

    private boolean isStopped() {
        return stopInLiquids.getValue() && (mc.player.isTouchingWater() || mc.player.isInLava());
    }

    private boolean hasMovementInput() {
        Vec2f input = mc.player.input.getMovementInput();
        return input.x != 0.0f || input.y != 0.0f;
    }

    private float movementYaw(float yaw) {
        Vec2f input = mc.player.input.getMovementInput();
        return yaw - (float) Math.toDegrees(Math.atan2(input.x, input.y));
    }

    private double baseSpeed() {
        double speed = 0.2873;
        StatusEffectInstance swiftness = mc.player.getStatusEffect(StatusEffects.SPEED);
        if (swiftness != null) speed *= 1.0 + 0.2 * (swiftness.getAmplifier() + 1);
        StatusEffectInstance slowness = mc.player.getStatusEffect(StatusEffects.SLOWNESS);
        if (vanillaSlowdown.getValue() && slowness != null) speed /= 1.0 + 0.2 * (slowness.getAmplifier() + 1);
        return speed;
    }
}
