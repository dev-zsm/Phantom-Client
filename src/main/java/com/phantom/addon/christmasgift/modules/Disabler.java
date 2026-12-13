package com.phantom.addon.christmasgift.modules;

import com.phantom.addon.christmasgift.util.GameLeftEvent;
import com.phantom.event.impl.network.PacketEvent;

import com.phantom.settings.Setting;

import com.phantom.modules.Module;

import com.phantom.event.system.Subscribe;

import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.MovementType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerActionResponseS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;
import com.phantom.addon.christmasgift.ChristmasGiftAddon;
import com.phantom.addon.christmasgift.compat.McCompat;
import com.phantom.mixin.christmasgift.ClientInputAccessor;
import com.phantom.mixin.christmasgift.ClientLevelAccessor;
import com.phantom.mixin.christmasgift.EntityRotationAccessor;
import com.phantom.mixin.christmasgift.MultiPlayerGameModeInvoker;
import com.phantom.addon.christmasgift.modules.mace.MaceFlightController;
import com.phantom.addon.christmasgift.util.ChunkLoadAhead;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Edge-riptide flight disabler ported from Arketamine EdgeFlyModule for Meteor Client 26.3.
 */
public class Disabler extends Module {
    private enum Phase {
        WAIT,
        AIM_PAD,
        SETUP_PAD,
        CLIMB_PAD,
        AIM_WATER,
        SETUP_WATER,
        SETTLE,
        SHIELD,
        TRIGGER,
        FLY,
        LOST
    }

    private static final float TRIGGER_YAW = -1.0e30f;
    private static final int SHIELD_TICKS = 5;
    private static final int BLOCK_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final double UNLOADED_TIMER_SPEED = 0.4;
    private static Disabler INSTANCE;

    private final Setting<Double> speed = num("Speed", "Horizontal flight speed per tick.", 4.0, 0.1, 12.0);

    private final Setting<Double> verticalSpeed = num("VerticalSpeed", "Vertical flight speed per tick.", 2.0, 0.1, 12.0);

    private final Setting<Boolean> autoMove = bool("AutoMove", "Automatically walks onto a nearby east/south edge.", true);

    private final Setting<Boolean> autoSetup = bool("AutoSetup", "Automatically builds a temporary setup pad and ghost water.", true);

    private final Setting<Boolean> hideSetup = bool("HideSetup", "Renders setup pad blocks locally as barriers.", true).setVisibility(v -> autoSetup.getValue());

    private final Setting<Boolean> antiKick = bool("AntiKick", "Sends tiny downward pulses to prevent vanilla floating kicks.", true);

    private final Setting<Integer> antiKickDelay = num("AntiKickDelay", "Ticks between downward anti-kick pulses.", 40, 1, 60).setVisibility(v -> antiKick.getValue());

    private final Setting<Boolean> cancelOnSetback = bool("CancelOnSetback", "Disarms Disabler when the server sends a position correction.", true);

    private final Setting<Boolean> debug = bool("Debug", "Logs Disabler phase transitions.", false);

    private final Setting<Boolean> slowForUnloadedChunks = bool("SlowForUnloaded", "Temporarily slows client timer when flying toward unloaded chunks.", true).setPage("Flight");

    private final Setting<Double> chunkLookAhead = num("ChunkLookAhead", "Look-ahead distance for unloaded chunk detection.", 64.0, 16.0, 128.0).setPage("Flight").setVisibility(v -> slowForUnloadedChunks.getValue());

    private final Map<BlockPos, BlockState> sessionOriginalBlocks = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> sessionGhostBlocks = new LinkedHashMap<>();
    private final Set<BlockPos> sessionGhostWater = new HashSet<>();

    private ClientWorld boundLevel;
    private Phase phase = Phase.WAIT;
    private ClientPlayerEntity player;
    private boolean holdingHotbar;
    private int trackedServerSlot = -1;
    private boolean timerSlowing;
    private Vec3d anchor = Vec3d.ZERO;
    private int shieldSlot = -1;
    private int tridentSlot = -1;
    private int frame;
    private int phaseStartFrame;
    private int shieldFrame;
    private int floatingTicks;
    private boolean nativeMovement;
    private boolean sentMovement;
    private boolean exclusiveMovement;
    private boolean ownPacket;
    private boolean shieldUsing;
    private boolean restoreLook;
    private boolean waitSneakRelease;
    private boolean triggerPacketSent;
    private boolean releaseAfterFlightMovement;
    private boolean releaseOnNextTick;
    private PlayerMoveC2SPacket permittedMovement;
    private String state;

    private BlockPos padPos;
    private BlockPos waterPos;
    private float padAimYaw;
    private float padAimPitch;
    private float waterAimYaw;
    private float waterAimPitch;
    private Runnable queuedStagePreBurst;
    private Runnable queuedStagePostBurst;
    private Vec3d externalMove;
    private boolean hasExternalMove;

    private boolean steerActive;
    private float steerYaw;
    private float steerPitch;
    private boolean steerHasPitch;
    private boolean steerForward;
    private boolean steerJump;
    private boolean steerShift;

    public Disabler() {
        super("Disabler", "Edge-riptide flight disabler (EdgeFly). Needs ViaFabricPlus set to 1.20.5.", Category.MOVEMENT);
        INSTANCE = this;
    }

    public static Disabler getInstance() {
        return INSTANCE != null && INSTANCE.isEnabled() ? INSTANCE : null;
    }

    public static boolean isModuleEnabled() {
        return getInstance() != null;
    }

    public static boolean isActivelyFlying() {
        Disabler m = getInstance();
        return m != null && m.phase == Phase.FLY && !m.holdingHotbar;
    }

    public static String currentStatus() {
        Disabler m = getInstance();
        return m == null ? null : m.getDisplayInfo();
    }

    public static double configuredSpeed() {
        Disabler m = getInstance();
        return m == null ? 4.0 : m.speed.getValue();
    }

    public static void submitAutoMaceMove(double dx, double dy, double dz) {
        Disabler m = getInstance();
        if (m == null || m.phase != Phase.FLY) return;
        m.externalMove = new Vec3d(dx, dy, dz);
        m.hasExternalMove = true;
    }

    public static void onPlayerPreTickStatic() {
        Disabler m = getInstance();
        if (m != null) m.onPlayerPreTick();
    }

    public static void onMovementPreStatic() {
        Disabler m = getInstance();
        if (m != null) m.onMovementPre();
    }

    public static void onMovementPostStatic() {
        Disabler m = getInstance();
        if (m != null) m.onMovementPost();
    }

    public static void applyInputStatic(ClientPlayerEntity p) {
        Disabler m = getInstance();
        if (m == null || p == null) return;
        p.input.playerInput = m.applyInput(p.input.playerInput);
        if (m.suppressesSprint()) {
            p.setSprinting(false);
        }
    }

    public static boolean handleTravelStatic() {
        Disabler m = getInstance();
        return m != null && m.handleTravel();
    }

    public static boolean isSteeringStatic() {
        Disabler m = getInstance();
        return m != null && m.steerActive;
    }

    public static float getSteerYawStatic() {
        Disabler m = getInstance();
        return m != null ? m.steerYaw : 0.0f;
    }

    public static float getSteerPitchStatic(float fallback) {
        Disabler m = getInstance();
        return m != null && m.steerHasPitch ? m.steerPitch : fallback;
    }

    public static void onPacketReceivePostStatic(Packet<?> packet) {
        Disabler m = getInstance();
        if (m != null) m.onPacketReceivePost(packet);
    }

    public boolean suppressesSprint() {
        return isEnabled() && phase != Phase.LOST;
    }

    @Override
    public void onEnable() {
        resetRunState();
        if (!nullCheck()) {
            if (mc.world != boundLevel) {
                clearSessionGhosts();
                boundLevel = mc.world;
            }
            player = mc.player;
            trackedServerSlot = player.getInventory().getSelectedSlot();
        }
    }

    @Override
    public void onDisable() {
        resetRunState();
    }

    @Override
    public String getDisplayInfo() {
        return state;
    }

    private void onPlayerPreTick() {
        queuedStagePreBurst = null;
        queuedStagePostBurst = null;
        if (nullCheck()) return;
        if (mc.world != boundLevel) {
            clearSessionGhosts();
            resetRunState();
            boundLevel = mc.world;
            player = mc.player;
        }
        if (player != mc.player) {
            resetRunState();
            player = mc.player;
        }

        nativeMovement = sentMovement = triggerPacketSent = false;
        permittedMovement = null;
        if (releaseOnNextTick) {
            releaseHold();
            releaseOnNextTick = false;
        }
        exclusiveMovement = phase == Phase.SHIELD || phase == Phase.TRIGGER;
        frame++;

        if (waitSneakRelease && mc.options != null && !mc.options.sneakKey.isPressed()) {
            waitSneakRelease = false;
        }
        if (phase == Phase.SHIELD && shieldUsing && !player.isUsingItem()) {
            player.setCurrentHand(Hand.MAIN_HAND);
        }
        if (phase == Phase.SHIELD && (frame < shieldFrame + 1 || frame > shieldFrame + SHIELD_TICKS || !holdingHotbar)) {
            lose("Preparation interrupted");
            return;
        }
        if (phase == Phase.FLY) {
            stopSteer();
            if (mc.player.isDead() || mc.player.hasVehicle()
                    || mc.player.isGliding() || mc.player.getAbilities().flying) {
                lose("Interrupted");
                return;
            }
            updateUnloadedChunkSlowdown();
            return;
        }
        releaseTimerSlowdown();
        if (phase == Phase.LOST || phase == Phase.TRIGGER || phase == Phase.SHIELD) {
            return;
        }

        String itemBlocker = checkRequiredGear();
        if (itemBlocker != null) {
            stopSteer();
            status(itemBlocker);
            return;
        }

        switch (phase) {
            case WAIT -> tickWait();
            case AIM_PAD -> tickAimPad();
            case SETUP_PAD -> tickSetupPad();
            case CLIMB_PAD -> tickClimbPad();
            case AIM_WATER -> tickAimWater();
            case SETUP_WATER -> tickSetupWater();
            case SETTLE -> tickSettle();
            default -> {}
        }
    }

    private void tickWait() {
        if (player.isSprinting()) player.setSprinting(false);
        if (player.isOnGround() && player.verticalCollision && supported() && eastOrSouthOverhangReady() && wet()) {
            enterPhase(Phase.SETTLE);
            steerHold(player.getYaw(), player.getPitch(), false, true);
            status("Stabilizing");
            return;
        }

        if (!autoMove.getValue() && !autoSetup.getValue()) {
            stopSteer();
            if (!player.isOnGround() || !supported()) status("Stand on ground");
            else if (!eastOrSouthOverhangReady()) status("Sneak on east/south edge");
            else if (!wet()) status("Need water or rain");
            return;
        }

        if (!player.isOnGround() || !supported()) {
            stopSteer();
            status("Stand on ground");
            return;
        }

        BlockPos currentFoot = BlockPos.ofFloored(player.getX(), player.getY() - 0.05, player.getZ());
        if (autoMove.getValue() && isEastDropBlock(currentFoot) && (wetAtEastEdgeOf(currentFoot) || canPlaceWaterEastOf(currentFoot))) {
            padPos = currentFoot.toImmutable();
            waterPos = mc.world.getBlockState(padPos.east()).isAir() ? padPos.east() : null;
            enterPhase(Phase.CLIMB_PAD);
            tickClimbPad();
            return;
        }

        if (autoSetup.getValue()) {
            BlockPos candidatePad = findSetupPadSite();
            if (candidatePad != null) {
                padPos = candidatePad;
                waterPos = padPos.east();
                BlockPos support = padPos.down();
                BlockPos sacSupport = findAdjacentGroundSupport(support, padPos);
                if (sacSupport != null) {
                    Vec3d eye = new Vec3d(player.getX(), player.getY() + (player.isSneaking() ? 1.27 : 1.62), player.getZ());
                    Vec3d hit1 = new Vec3d(support.getX() + 0.5, support.getY() + 1.0, support.getZ() + 0.5);
                    Vec3d shared = sharedAim(eye, support, sacSupport, hit1);
                    float[] angles = lookAngles(eye, shared);
                    padAimYaw = angles[0];
                    padAimPitch = angles[1];
                    enterPhase(Phase.AIM_PAD);
                    steerHold(padAimYaw, padAimPitch, true, player.isSneaking());
                    status("Aiming pad");
                    return;
                }
            }
        }

        stopSteer();
        status(wet() ? "Need east/south edge or blocks" : "Need blocks + water bucket (or rain)");
    }

    private void tickAimPad() {
        if (!player.isOnGround() || padPos == null || new Box(padPos).intersects(player.getBoundingBox())) {
            if (padPos != null && new Box(padPos).intersects(player.getBoundingBox())) {
                Vec3d away = new Vec3d(player.getX() - (padPos.getX() + 0.5), 0, player.getZ() - (padPos.getZ() + 0.5));
                float awayYaw = away.lengthSquared() > 1.0e-4
                        ? (float) (Math.toDegrees(Math.atan2(away.z, away.x)) - 90.0)
                        : 0.0f;
                steerMove(awayYaw, true, false, true);
                phaseStartFrame = frame;
                status("Stepping clear of pad");
                return;
            }
            enterPhase(Phase.WAIT);
            return;
        }
        BlockPos support = padPos.down();
        BlockPos sacSupport = findAdjacentGroundSupport(support, padPos);
        if (sacSupport == null) {
            enterPhase(Phase.WAIT);
            return;
        }
        boolean keepSneak = player.isSneaking();
        Vec3d eye = new Vec3d(player.getX(), player.getY() + (keepSneak ? 1.27 : 1.62), player.getZ());
        Vec3d hit1 = new Vec3d(support.getX() + 0.5, support.getY() + 1.0, support.getZ() + 0.5);
        Vec3d shared = sharedAim(eye, support, sacSupport, hit1);
        float[] angles = lookAngles(eye, shared);
        padAimYaw = angles[0];
        padAimPitch = angles[1];
        steerHold(padAimYaw, padAimPitch, true, keepSneak);
        if (frame - phaseStartFrame >= 2 && player.getVelocity().horizontalLengthSquared() < 1.0e-6) {
            enterPhase(Phase.SETUP_PAD);
            status("Placing edge pad");
        }
    }

    private void tickSetupPad() {
        int blockSlot = findSolidBlockSlot();
        if (blockSlot < 0 || padPos == null) {
            lose("Need >= 2 full blocks in hotbar");
            return;
        }
        BlockPos support = padPos.down();
        BlockPos sacSupport = findAdjacentGroundSupport(support, padPos);
        if (sacSupport == null) {
            lose("No adjacent ground for setup");
            return;
        }

        boolean keepSneak = player.isSneaking();
        Vec3d hit1 = new Vec3d(support.getX() + 0.5, support.getY() + 1.0, support.getZ() + 0.5);
        Vec3d hit2 = new Vec3d(sacSupport.getX() + 0.5, sacSupport.getY() + 1.0, sacSupport.getZ() + 0.5);
        steerHold(padAimYaw + 0.15f, padAimPitch, true, keepSneak);

        ItemStack blockStack = player.getInventory().getStack(blockSlot);
        BlockState realState = ((BlockItem) blockStack.getItem()).getBlock().getDefaultState();
        int seq = nextSequence();
        applySessionGhostBlock(padPos, realState);

        final int useSlot = blockSlot;
        final BlockHitResult bhr1 = new BlockHitResult(hit1, Direction.UP, support.toImmutable(), false);
        final BlockHitResult bhr2 = new BlockHitResult(hit2, Direction.UP, sacSupport.toImmutable(), false);
        final int prevSlot = currentServerSlot();

        queuedStagePreBurst = () -> {
            if (prevSlot != useSlot) sendOwn(new UpdateSelectedSlotC2SPacket(useSlot));
            sendOffhandSwap();
            sendOwn(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, bhr1, seq));
            sendOwn(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, bhr2, seq));
        };
        queuedStagePostBurst = () -> {
            sendOffhandSwap();
            if (prevSlot != useSlot && prevSlot >= 0) sendOwn(new UpdateSelectedSlotC2SPacket(prevSlot));
            sendInventoryResync(useSlot);
        };

        enterPhase(Phase.CLIMB_PAD);
        status("Placed edge pad");
    }

    private void tickClimbPad() {
        if (padPos == null || frame - phaseStartFrame > 80) {
            lose("Could not reach edge pad");
            return;
        }
        double topY = padPos.getY() + 1.0;
        if (player.getY() < topY - 0.05) {
            Vec3d center = new Vec3d(padPos.getX() + 0.5, topY, padPos.getZ() + 0.5);
            double dist = Math.hypot(center.x - player.getX(), center.z - player.getZ());
            float yaw = (float) (Math.toDegrees(Math.atan2(center.z - player.getZ(), center.x - player.getX())) - 90.0);
            boolean jump = player.isOnGround() && dist <= 1.25;
            steerMove(yaw, true, jump, false);
            status("Stepping onto pad");
            return;
        }

        double zStart = padPos.getZ() + 0.35;
        double zErr = zStart - player.getZ();
        if (Math.abs(zErr) > 0.12) {
            float zYaw = zErr > 0 ? 0.0f : 180.0f;
            steerMove(zYaw, true, false, true);
            status("Centering on pad");
            return;
        }

        double targetEdgeX = padPos.getX() + 1.255;
        if (player.getX() < targetEdgeX || !eastOverhangReadyForPad()) {
            steerMove(-90.0f, true, false, true);
            status("Sliding to east edge");
            return;
        }

        if (wet()) {
            enterPhase(Phase.SETTLE);
            steerHold(0.5f, player.getPitch(), false, true);
            status("Stabilizing");
            return;
        }

        int waterBucketSlot = findWaterBucketSlot();
        if (waterBucketSlot >= 0 && waterPos != null && isSolidSupport(waterPos.down())) {
            BlockHitResult sacBhr = findSacrificialHitForWater(waterPos);
            if (sacBhr == null) {
                lose("No ground for water confirm");
                return;
            }
            Vec3d eye = new Vec3d(player.getX(), player.getY() + 1.27, player.getZ());
            Vec3d waterAimPoint = computeWaterAndSacSharedAim(eye, waterPos.down(), sacBhr.getBlockPos());
            float[] angles = lookAngles(eye, waterAimPoint);
            waterAimYaw = angles[0];
            waterAimPitch = angles[1];
            enterPhase(Phase.AIM_WATER);
            steerHold(waterAimYaw, waterAimPitch, true, true);
            status("Aiming water");
            return;
        }

        lose("Need water bucket or rain");
    }

    private void tickAimWater() {
        if (!player.isOnGround() || !eastOverhangReadyForPad()) {
            enterPhase(Phase.CLIMB_PAD);
            return;
        }
        BlockHitResult sacBhr = findSacrificialHitForWater(waterPos);
        if (sacBhr == null) {
            lose("No ground for water confirm");
            return;
        }
        Vec3d eye = new Vec3d(player.getX(), player.getY() + 1.27, player.getZ());
        Vec3d waterAimPoint = computeWaterAndSacSharedAim(eye, waterPos.down(), sacBhr.getBlockPos());
        float[] angles = lookAngles(eye, waterAimPoint);
        waterAimYaw = angles[0];
        waterAimPitch = angles[1];
        steerHold(waterAimYaw, waterAimPitch, true, true);
        if (frame - phaseStartFrame >= 2 && player.getVelocity().horizontalLengthSquared() < 1.0e-6) {
            enterPhase(Phase.SETUP_WATER);
            status("Placing ghost water");
        }
    }

    private void tickSetupWater() {
        int waterSlot = findWaterBucketSlot();
        int blockSlot = findSolidBlockSlot();
        if (waterSlot < 0 || blockSlot < 0 || waterPos == null) {
            lose("Need water bucket + blocks in hotbar");
            return;
        }
        BlockHitResult sacBhr = findSacrificialHitForWater(waterPos);
        if (sacBhr == null) {
            lose("No ground for water confirm");
            return;
        }

        steerHold(waterAimYaw + 0.15f, waterAimPitch, true, true);
        int seq0 = nextSequence();
        int seq = nextSequence();
        sessionGhostWater.add(waterPos.toImmutable());

        final int primerSlot = tridentSlot >= 0 ? tridentSlot : shieldSlot;
        final int prevSlot = currentServerSlot();
        final float aimYaw = waterAimYaw + 0.15f;
        final float aimPitch = waterAimPitch;

        queuedStagePreBurst = () -> {
            if (primerSlot >= 0) {
                if (currentServerSlot() != primerSlot) sendOwn(new UpdateSelectedSlotC2SPacket(primerSlot));
                sendOffhandSwap();
                sendOwn(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, sacBhr, seq0));
                sendOffhandSwap();
            }

            sendOwn(new UpdateSelectedSlotC2SPacket(waterSlot));
            sendOffhandSwap();
            sendOwn(new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, seq, aimYaw, aimPitch));
            sendOffhandSwap();

            if (blockSlot != waterSlot) {
                sendOwn(new UpdateSelectedSlotC2SPacket(blockSlot));
            } else {
                int alt = (waterSlot + 1) % 9;
                sendOwn(new UpdateSelectedSlotC2SPacket(alt));
                sendOwn(new UpdateSelectedSlotC2SPacket(blockSlot));
            }
            sendOffhandSwap();
            sendOwn(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, sacBhr, seq));
        };
        queuedStagePostBurst = () -> {
            sendOffhandSwap();
            if (prevSlot >= 0) {
                sendOwn(new UpdateSelectedSlotC2SPacket(prevSlot));
            }
            sendInventoryResync(waterSlot);
        };

        enterPhase(Phase.SETTLE);
        steerYaw = 0.5f;
        status("Stabilizing");
    }

    private void tickSettle() {
        steerHold(0.5f, player.getPitch(), false, true);
        if (!player.isOnGround() || !supported() || !eastOrSouthOverhangReady()) {
            if (padPos != null && autoMove.getValue()) {
                enterPhase(Phase.CLIMB_PAD);
                return;
            }
            lose("Moved off edge");
            return;
        }
        if (!wet()) {
            lose("Need water or rain");
            return;
        }
        boolean stationary = player.isSneaking()
                && player.getVelocity().horizontalLengthSquared() < 1.0e-7
                && frame - phaseStartFrame >= 2;
        if (!stationary) {
            status("Stabilizing");
            return;
        }
        startShieldPreparation(0.5f);
    }

    private PlayerInput applyInput(PlayerInput input) {
        if (!isEnabled() || player == null || mc.player != player) return input;
        if (steerActive && (phase == Phase.AIM_PAD || phase == Phase.SETUP_PAD || phase == Phase.CLIMB_PAD
                || phase == Phase.AIM_WATER || phase == Phase.SETUP_WATER || phase == Phase.SETTLE)) {
            return setDirectInput(steerForward, steerJump, steerShift);
        }
        if (phase == Phase.SHIELD) {
            boolean middle = frame > shieldFrame && frame < shieldFrame + SHIELD_TICKS;
            steerYaw = alongEdgeWalkYaw();
            steerHasPitch = false;
            steerActive = true;
            return setDirectInput(middle, false, !middle);
        }
        if (phase == Phase.TRIGGER) {
            stopSteer();
            PlayerInput holdSneak = new PlayerInput(false, false, false, false, false, true, false);
            player.input.playerInput = holdSneak;
            ((ClientInputAccessor) player.input).tridentfly$setMoveVector(Vec2f.ZERO);
            return holdSneak;
        }
        if (phase == Phase.FLY) {
            stopSteer();
            player.input.playerInput = PlayerInput.DEFAULT;
            ((ClientInputAccessor) player.input).tridentfly$setMoveVector(Vec2f.ZERO);
            return PlayerInput.DEFAULT;
        }
        return input;
    }

    private PlayerInput setDirectInput(boolean forward, boolean jump, boolean shift) {
        PlayerInput desired = new PlayerInput(forward, false, false, false, jump, shift, false);
        player.input.playerInput = desired;
        ((ClientInputAccessor) player.input).tridentfly$setMoveVector(forward ? new Vec2f(0.0f, 1.0f) : Vec2f.ZERO);
        return desired;
    }

    private boolean handleTravel() {
        if (!isEnabled() || player == null || mc.player != player) return false;
        if (phase == Phase.SHIELD && frame >= shieldFrame + SHIELD_TICKS) {
            player.setVelocity(Vec3d.ZERO);
            return true;
        }
        if (phase == Phase.TRIGGER) {
            player.setVelocity(Vec3d.ZERO);
            return true;
        }
        if (phase != Phase.FLY) return false;
        Vec3d start = player.getEntityPos();
        Vec3d move;
        if (hasExternalMove && externalMove != null) {
            Vec3d requested = externalMove;
            hasExternalMove = false;
            externalMove = null;
            updateUnloadedChunkSlowdownForHeading(new Vec3d(requested.x, 0.0, requested.z));
            move = clampFlightMove(requested);
        } else {
            move = flightMovement();
        }
        player.setVelocity(move);
        player.move(MovementType.SELF, move);
        player.setVelocity(Vec3d.ZERO);
        double actualDy = player.getY() - start.y;
        if (player.isOnGround() || actualDy > 0.0) {
            player.onLanding();
        } else if (actualDy < 0.0) {
            player.fallDistance += (float) (-actualDy);
        }
        return true;
    }

    private void onMovementPre() {
        if (queuedStagePreBurst != null) {
            Runnable pre = queuedStagePreBurst;
            queuedStagePreBurst = null;
            pre.run();
        }

        nativeMovement = true;
        sentMovement = false;
        if (nullCheck() || mc.getNetworkHandler() == null || mc.interactionManager == null || phase == Phase.LOST) return;

        if (phase == Phase.AIM_PAD || phase == Phase.SETUP_PAD || phase == Phase.AIM_WATER || phase == Phase.SETUP_WATER
                || phase == Phase.SETTLE || phase == Phase.SHIELD || phase == Phase.TRIGGER || phase == Phase.FLY) {
            var cache = (EntityRotationAccessor) player;
            cache.tridentfly$setPositionReminder(20);
            if (phase == Phase.FLY && restoreLook) {
                cache.tridentfly$setXRotLast(player.getPitch() - 4.0f);
            }
        }

        if (phase != Phase.SHIELD) return;

        boolean finalPrep = frame >= shieldFrame + SHIELD_TICKS;
        if (!holdingHotbar
                || !player.isOnGround()
                || (finalPrep && !player.isSneaking())
                || !player.getInventory().getStack(shieldSlot).isOf(Items.SHIELD)
                || !isRiptide(tridentSlot)
                || !wet()
                || !eastOrSouthEdge()) {
            lose("Preparation changed; toggle to rearm");
            return;
        }

        anchor = player.getEntityPos();
        if (finalPrep) {
            ownPacket = true;
            try {
                select(tridentSlot);
                mc.getNetworkHandler().sendPacket(releasePacket());
                player.clearActiveItem();
                shieldUsing = false;
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.OnGroundOnly(false, player.horizontalCollision));
                sentMovement = false;
                permittedMovement = null;
            } finally {
                ownPacket = false;
            }
            phase = Phase.TRIGGER;
            exclusiveMovement = true;
            status("Trigger");
        }
    }

    private void onMovementPost() {
        hasExternalMove = false;
        externalMove = null;
        if (queuedStagePostBurst != null) {
            Runnable post = queuedStagePostBurst;
            queuedStagePostBurst = null;
            post.run();
        }
        nativeMovement = false;
        if (exclusiveMovement && !sentMovement) lose("Movement blocked");
        if (phase == Phase.FLY && !triggerPacketSent && releaseAfterFlightMovement && sentMovement) {
            releaseAfterFlightMovement = false;
            releaseOnNextTick = true;
        }
    }

    @Subscribe(priority = 200)
    private void guardPackets(PacketEvent.Send event) {
        if (!mc.isOnThread() || ownPacket || event.isCancelled()) return;
        Packet<?> packet = event.getPacket();
        if (exclusiveMovement && packet instanceof PlayerMoveC2SPacket move && move != permittedMovement
                && (!nativeMovement || sentMovement)) {
            event.cancel();
        } else if (holdingHotbar && (packet instanceof UpdateSelectedSlotC2SPacket
                || packet instanceof ClickSlotC2SPacket
                || packet instanceof PlayerInteractItemC2SPacket
                || packet instanceof PlayerInteractBlockC2SPacket
                || (packet instanceof PlayerActionC2SPacket action
                && action.getAction() == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM))) {
            event.cancel();
        }
    }

    @Subscribe(priority = -200)
    private void onSend(PacketEvent.Send event) {
        if (!mc.isOnThread() || !nativeMovement || sentMovement || event.isCancelled()
                || !(event.getPacket() instanceof PlayerMoveC2SPacket move)) {
            return;
        }
        if (phase == Phase.TRIGGER) {
            PlayerMoveC2SPacket trigger = new PlayerMoveC2SPacket.Full(
                    anchor.x, anchor.y, anchor.z, TRIGGER_YAW, 0.0f, true, move.horizontalCollision());
            PacketEvent.sendSilently(trigger);
            MaceFlightController.onSentMovePacket(trigger);
            event.cancel();
            phase = Phase.FLY;
            floatingTicks = 0;
            waitSneakRelease = mc.options != null && mc.options.sneakKey.isPressed();
            restoreLook = true;
            triggerPacketSent = true;
            releaseAfterFlightMovement = true;
            status("Flight");
            if (debug.getValue()) {
                com.phantom.Phantom.LOGGER.info("[Disabler] trigger sent pos={} yaw={}", anchor, TRIGGER_YAW);
            }
            permittedMovement = trigger;
            sentMovement = true;
            return;
        }
        if (phase == Phase.FLY) {
            restoreLook = false;
        }
        permittedMovement = move;
        sentMovement = true;
    }

    @Subscribe(priority = -300)
    private void onSent(PacketEvent.Sent event) {
        if (!mc.isOnThread()) return;
        if (event.getPacket() instanceof UpdateSelectedSlotC2SPacket carry) {
            trackedServerSlot = carry.getSelectedSlot();
        }
    }

    @Subscribe
    private void onReceive(PacketEvent.Receive event) {
        Packet<?> packet = event.getPacket();
        if (phase == Phase.FLY && packet instanceof EntityVelocityUpdateS2CPacket motion
                && mc.player != null && McCompat.getEntityMotionId(motion) == mc.player.getId()) {
            event.cancel();
            return;
        }
        if (phase != Phase.SHIELD && phase != Phase.TRIGGER && phase != Phase.FLY) return;
        if ((packet instanceof PlayerPositionLookS2CPacket
                || (phase != Phase.FLY && packet instanceof EntityVelocityUpdateS2CPacket motion
                && mc.player != null && McCompat.getEntityMotionId(motion) == mc.player.getId()))
                && cancelOnSetback.getValue()) {
            Runnable reset = () -> lose("Server correction; toggle to rearm");
            if (mc.isOnThread()) reset.run();
            else mc.execute(reset);
        }
    }

    private void onPacketReceivePost(Packet<?> packet) {
        if (packet instanceof GameJoinS2CPacket || packet instanceof PlayerRespawnS2CPacket) {
            Runnable reset = () -> {
                clearSessionGhosts();
                resetRunState();
            };
            if (mc.isOnThread()) reset.run();
            else mc.execute(reset);
            return;
        }
        if (mc.world == null || mc.world != boundLevel || sessionGhostBlocks.isEmpty()) return;
        if (packet instanceof BlockUpdateS2CPacket update) {
            BlockState real = sessionGhostBlocks.get(update.getPos());
            if (real != null) {
                BlockState visual = padVisualState(real);
                if (!mc.world.getBlockState(update.getPos()).equals(visual)) {
                    mc.world.setBlockState(update.getPos(), visual, BLOCK_FLAGS);
                }
            }
        } else if (packet instanceof ChunkDeltaUpdateS2CPacket section) {
            section.visitUpdates((pos, incoming) -> {
                BlockState real = sessionGhostBlocks.get(pos);
                if (real != null) {
                    mc.world.setBlockState(pos.toImmutable(), padVisualState(real), BLOCK_FLAGS);
                }
            });
        } else if (packet instanceof PlayerActionResponseS2CPacket) {
            for (var entry : sessionGhostBlocks.entrySet()) {
                BlockState visual = padVisualState(entry.getValue());
                if (!mc.world.getBlockState(entry.getKey()).equals(visual)) {
                    mc.world.setBlockState(entry.getKey(), visual, BLOCK_FLAGS);
                }
            }
        }
    }

    @Subscribe
    private void onGameLeft(GameLeftEvent event) {
        trackedServerSlot = -1;
        clearSessionGhosts();
        resetRunState();
    }

    private boolean startShieldPreparation(float useYaw) {
        holdingHotbar = true;
        anchor = player.getEntityPos();
        ownPacket = true;
        try {
            select(shieldSlot);
            int seq = nextSequence();
            mc.getNetworkHandler().sendPacket(new PlayerInteractItemC2SPacket(
                    Hand.MAIN_HAND, seq, useYaw, player.getPitch()));
            player.setCurrentHand(Hand.MAIN_HAND);
            shieldUsing = true;
        } finally {
            ownPacket = false;
        }
        phase = Phase.SHIELD;
        shieldFrame = frame;
        exclusiveMovement = true;
        status("Shield");
        return true;
    }

    private String checkRequiredGear() {
        if (player.isDead() || player.isSpectator() || player.hasVehicle()
                || player.isGliding() || player.getAbilities().flying || player.isInLava()) {
            return "Stand on foot";
        }
        if (player.currentScreenHandler != player.playerScreenHandler || !player.currentScreenHandler.getCursorStack().isEmpty()) {
            return "Close container";
        }
        shieldSlot = tridentSlot = -1;
        for (int slot = 0; slot < 9; slot++) {
            if (shieldSlot < 0 && player.getInventory().getStack(slot).isOf(Items.SHIELD)) shieldSlot = slot;
            if (tridentSlot < 0 && isRiptide(slot)) tridentSlot = slot;
        }
        if (shieldSlot < 0) return "Need hotbar Shield";
        if (tridentSlot < 0) return "Need hotbar Riptide Trident";
        return null;
    }

    private BlockPos findSetupPadSite() {
        if (findSolidBlockSlot() < 0) return null;
        boolean needWater = !mc.world.isRaining();
        if (needWater && findWaterBucketSlot() < 0) return null;
        ItemStack offhand = player.getOffHandStack();
        if (!offhand.isEmpty() && offhand.getItem() instanceof BlockItem) return null;

        int bx = MathHelper.floor(player.getX());
        int by = MathHelper.floor(player.getY() + 0.02);
        int bz = MathHelper.floor(player.getZ());
        Box playerBox = player.getBoundingBox();

        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -2; dx <= 1; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos pad = new BlockPos(bx + dx, by, bz + dz);
                if (sessionGhostBlocks.containsKey(pad) || sessionGhostWater.contains(pad)) continue;
                if (!mc.world.getBlockState(pad).isReplaceable()) continue;
                if (!isSolidSupport(pad.down())) continue;
                if (new Box(pad.down()).squaredMagnitude(player.getEyePos()) > 3.8 * 3.8) continue;
                if (!mc.world.getBlockState(pad.up()).isAir() || !mc.world.getBlockState(pad.up(2)).isAir()) continue;

                BlockPos dropEast = pad.east();
                if (sessionGhostBlocks.containsKey(dropEast)
                        || sessionGhostWater.contains(dropEast.up())
                        || sessionGhostWater.contains(dropEast.up(2))) continue;
                if (!mc.world.getBlockState(dropEast).isAir()
                        || !mc.world.getBlockState(dropEast.up()).isAir()
                        || !mc.world.getBlockState(dropEast.up(2)).isAir()) continue;

                if (needWater && !wetAtEastEdgeOf(pad)) {
                    if (!isSolidSupport(dropEast.down())) continue;
                    if (findSacrificialHitForWaterAt(dropEast, pad) == null) continue;
                }
                if (findAdjacentGroundSupport(pad.down(), pad) == null) continue;

                boolean overlaps = new Box(pad).intersects(playerBox);
                double dist = player.getEntityPos().squaredDistanceTo(pad.getX() + 0.5, by, pad.getZ() + 0.5)
                        + (overlaps ? 8.0 : 0.0);
                if (dist < bestScore) {
                    bestScore = dist;
                    best = pad;
                }
            }
        }
        return best;
    }

    private BlockPos findAdjacentGroundSupport(BlockPos primarySupport, BlockPos excludeAbove) {
        Vec3d eye = player.getEyePos();
        Box pBox = player.getBoundingBox().contract(1.0e-4);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos adj = primarySupport.offset(dir);
            if (!isSolidSupport(adj)) continue;
            BlockPos target = adj.up();
            if (target.equals(excludeAbove) || sessionGhostBlocks.containsKey(target) || sessionGhostWater.contains(target)) continue;
            if (!mc.world.getBlockState(target).isReplaceable()) continue;
            if (new Box(target).intersects(pBox)) continue;
            double d = new Box(adj).squaredMagnitude(eye);
            if (d > 4.0 * 4.0) continue;
            if (d < bestDist) {
                bestDist = d;
                best = adj;
            }
        }
        return best;
    }

    private BlockHitResult findSacrificialHitForWater(BlockPos excludeWaterPos) {
        return findSacrificialHitForWaterAt(excludeWaterPos, padPos);
    }

    private BlockHitResult findSacrificialHitForWaterAt(BlockPos excludeWaterPos, BlockPos currentPad) {
        if (excludeWaterPos == null) return null;
        Box pBox = player.getBoundingBox().contract(1.0e-4);
        BlockPos waterGround = excludeWaterPos.down();
        Direction[] dirs = {Direction.EAST, Direction.SOUTH, Direction.NORTH};
        for (Direction dir : dirs) {
            BlockPos ground = waterGround.offset(dir);
            if (!isSolidSupport(ground)) continue;
            BlockPos target = ground.up();
            if (target.equals(excludeWaterPos) || target.equals(currentPad)
                    || sessionGhostBlocks.containsKey(target) || sessionGhostWater.contains(target)) continue;
            if (!mc.world.getBlockState(target).isAir()) continue;
            if (new Box(target).intersects(pBox)) continue;
            Vec3d hitVec = new Vec3d(ground.getX() + 0.5, ground.getY() + 1.0, ground.getZ() + 0.5);
            return new BlockHitResult(hitVec, Direction.UP, ground.toImmutable(), false);
        }
        return null;
    }

    private static Vec3d computeWaterAndSacSharedAim(Vec3d eye, BlockPos waterGround, BlockPos sacGround) {
        int dx = sacGround.getX() - waterGround.getX();
        int dz = sacGround.getZ() - waterGround.getZ();
        double seamX = waterGround.getX() + 0.5 + dx * 0.5;
        double seamZ = waterGround.getZ() + 0.5 + dz * 0.5;
        double seamY = waterGround.getY() + 0.78;
        if (dx > 0 && eye.x < seamX - 0.05 || dx < 0 && eye.x > seamX + 0.05
                || dz > 0 && eye.z < seamZ - 0.05 || dz < 0 && eye.z > seamZ + 0.05) {
            return new Vec3d(seamX, seamY, seamZ);
        }
        return new Vec3d(waterGround.getX() + 0.5 + dx * 0.48, waterGround.getY() + 1.0, waterGround.getZ() + 0.5 + dz * 0.48);
    }

    private boolean isEastDropBlock(BlockPos block) {
        if (!isSolidSupport(block)) return false;
        BlockPos east = block.east();
        return mc.world.getBlockState(east).getCollisionShape(mc.world, east).isEmpty()
                && mc.world.getBlockState(block.up()).isAir()
                && mc.world.getBlockState(block.up(2)).isAir()
                && mc.world.getBlockState(east.up()).isAir()
                && mc.world.getBlockState(east.up(2)).isAir();
    }

    private boolean canPlaceWaterEastOf(BlockPos block) {
        return findWaterBucketSlot() >= 0 && findSolidBlockSlot() >= 0 && isSolidSupport(block.east().down());
    }

    private boolean wetAtEastEdgeOf(BlockPos block) {
        double px = block.getX() + 1.27;
        double py = block.getY() + 1.0;
        double pz = block.getZ() + 0.5;
        return wetAt(new Box(px - 0.3, py, pz - 0.3, px + 0.3, py + 1.5, pz + 0.3));
    }

    private boolean isSolidSupport(BlockPos pos) {
        if (!mc.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.isReplaceable()) return false;
        if (!sessionGhostBlocks.containsKey(pos) && state.getBlock() instanceof BlockEntityProvider) return false;
        return state.isFullCube(mc.world, pos);
    }

    private int findSolidBlockSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isEmpty() || stack.getCount() < 2 || !(stack.getItem() instanceof BlockItem bi)) continue;
            Block block = bi.getBlock();
            if (block == Blocks.SCAFFOLDING || block instanceof BlockEntityProvider || block instanceof FallingBlock) continue;
            if (block.getDefaultState().isFullCube(mc.world, BlockPos.ORIGIN)) return i;
        }
        return -1;
    }

    private int findWaterBucketSlot() {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getStack(i).isOf(Items.WATER_BUCKET)) return i;
        }
        return -1;
    }

    private BlockState padVisualState(BlockState real) {
        return hideSetup.getValue() ? Blocks.BARRIER.getDefaultState() : real;
    }

    private void applySessionGhostBlock(BlockPos pos, BlockState real) {
        BlockPos key = pos.toImmutable();
        sessionOriginalBlocks.putIfAbsent(key, mc.world.getBlockState(key));
        sessionGhostBlocks.put(key, real);
        mc.world.setBlockState(key, padVisualState(real), BLOCK_FLAGS);
    }

    private void clearSessionGhosts() {
        if (mc.world != null && mc.world == boundLevel) {
            for (var entry : sessionOriginalBlocks.entrySet()) {
                mc.world.setBlockState(entry.getKey(), entry.getValue(), BLOCK_FLAGS);
            }
        }
        sessionOriginalBlocks.clear();
        sessionGhostBlocks.clear();
        sessionGhostWater.clear();
    }

    private void enterPhase(Phase next) {
        phase = next;
        phaseStartFrame = frame;
    }

    private void steerMove(float yaw, boolean forward, boolean jump, boolean shift) {
        steerActive = true;
        steerYaw = yaw;
        steerHasPitch = false;
        steerForward = forward;
        steerJump = jump;
        steerShift = shift;
    }

    private void steerHold(float yaw, float pitch, boolean withPitch, boolean shift) {
        steerActive = true;
        steerYaw = yaw;
        steerPitch = pitch;
        steerHasPitch = withPitch;
        steerForward = false;
        steerJump = false;
        steerShift = shift;
    }

    private void stopSteer() {
        steerActive = false;
        steerHasPitch = false;
        steerForward = steerJump = steerShift = false;
    }

    private boolean isRiptide(int slot) {
        ItemStack stack = player.getInventory().getStack(slot);
        if (!stack.isOf(Items.TRIDENT)) return false;
        ItemEnchantmentsComponent ench = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        for (var entry : ench.getEnchantmentEntries()) {
            if (entry.getKey().matchesKey(Enchantments.RIPTIDE) && entry.getIntValue() > 0) return true;
        }
        return false;
    }

    private boolean supported() {
        return !mc.world.isBlockSpaceEmpty(player, player.getBoundingBox().offset(0, -0.05, 0));
    }

    private boolean eastOrSouthEdge() {
        Box body = player.getBoundingBox();
        for (var shape : mc.world.getBlockCollisions(player, body.offset(0, -0.05, 0))) {
            for (Box support : shape.getBoundingBoxes()) {
                if (Math.abs(support.maxY - body.minY) > 0.06) continue;
                if ((body.maxX >= support.maxX - 0.0001 && body.minX < support.maxX - 1.0e-6)
                        || (body.maxZ >= support.maxZ - 0.0001 && body.minZ < support.maxZ - 1.0e-6)) {
                    return true;
                }
            }
        }
        return false;
    }

    private float alongEdgeWalkYaw() {
        if (padPos != null) {
            return player.getZ() <= padPos.getZ() + 0.55 ? 0.5f : 179.5f;
        }
        Box body = player.getBoundingBox().contract(1.0e-7);
        double step = player.getStepHeight();
        if (mc.world.isSpaceEmpty(player, body.offset(0.05, -step, 0.0))) {
            return (player.getZ() - MathHelper.floor(player.getZ())) <= 0.55 ? 0.5f : 179.5f;
        }
        return (player.getX() - MathHelper.floor(player.getX())) <= 0.55 ? -90.5f : 90.5f;
    }

    private boolean eastOverhangReadyForPad() {
        if (padPos == null) return eastOrSouthOverhangReady();
        Box body = player.getBoundingBox().contract(1.0e-7);
        return eastOrSouthEdge() && mc.world.isSpaceEmpty(player, body.offset(0.05, -player.getStepHeight(), 0.0));
    }

    private boolean eastOrSouthOverhangReady() {
        if (!eastOrSouthEdge()) return false;
        Box body = player.getBoundingBox().contract(1.0e-7);
        double step = player.getStepHeight();
        return mc.world.isSpaceEmpty(player, body.offset(0.05, -step, 0.0))
                || mc.world.isSpaceEmpty(player, body.offset(0.0, -step, 0.05));
    }

    private boolean wet() {
        return wetAt(player.getBoundingBox());
    }

    private boolean wetAt(Box body) {
        if (mc.world.isRaining()) return true;
        Box expanded = body.expand(0.1);
        for (BlockPos pos : BlockPos.iterate(
                BlockPos.ofFloored(expanded.minX, expanded.minY, expanded.minZ),
                BlockPos.ofFloored(expanded.maxX, expanded.maxY, expanded.maxZ))) {
            if (sessionGhostWater.contains(pos)) return true;
            if (!mc.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            var fluid = mc.world.getFluidState(pos);
            if (fluid.isIn(FluidTags.WATER)) return true;
        }
        return false;
    }

    private Vec3d flightMovement() {
        double forward = 0, strafe = 0, vertical = 0;
        if (!McCompat.hasOpenScreen(mc) && mc.options != null) {
            forward = (mc.options.forwardKey.isPressed() ? 1 : 0) - (mc.options.backKey.isPressed() ? 1 : 0);
            strafe = (mc.options.leftKey.isPressed() ? 1 : 0) - (mc.options.rightKey.isPressed() ? 1 : 0);
            vertical = (mc.options.jumpKey.isPressed() ? 1 : 0)
                    - (!waitSneakRelease && mc.options.sneakKey.isPressed() ? 1 : 0);
        }
        double yaw = Math.toRadians(player.getYaw());
        double hLimit = Math.min(12.0, Math.max(0.1, speed.getValue()));
        double vLimit = Math.min(12.0, Math.max(0.1, verticalSpeed.getValue()));
        Vec3d horiz = new Vec3d(strafe * Math.cos(yaw) - forward * Math.sin(yaw), 0,
                forward * Math.cos(yaw) + strafe * Math.sin(yaw));
        if (horiz.lengthSquared() > 1.0) horiz = horiz.normalize();
        Vec3d move = new Vec3d(horiz.x * hLimit, vertical * vLimit, horiz.z * hLimit);
        return clampFlightMove(move);
    }

    private Vec3d clampFlightMove(Vec3d move) {
        if (move.length() > 12.0) {
            move = move.normalize().multiply(12.0);
        }

        int interval = antiKickDelay.getValue();
        if (antiKick.getValue() && floatingTicks >= interval - 1 && move.y >= -0.03125) {
            double across = move.horizontalLength();
            double maxAcross = Math.sqrt(Math.max(0, 12.0 * 12.0 - 0.04 * 0.04));
            double scale = across > maxAcross ? maxAcross / across : 1.0;
            move = new Vec3d(move.x * scale, -0.04, move.z * scale);
        }
        int nextChunkX = ChunkSectionPos.getSectionCoord(MathHelper.floor(player.getX() + move.x));
        int nextChunkZ = ChunkSectionPos.getSectionCoord(MathHelper.floor(player.getZ() + move.z));
        if (!mc.world.isChunkLoaded(nextChunkX, nextChunkZ)
                || !mc.world.getWorldBorder().contains(player.getBoundingBox().offset(move))) {
            move = new Vec3d(0.0, move.y, 0.0);
        }
        floatingTicks = move.y < -0.03125 ? 0 : floatingTicks + 1;
        return move;
    }

    private void updateUnloadedChunkSlowdown() {
        if (hasExternalMove) return;
        if (!slowForUnloadedChunks.getValue() || phase != Phase.FLY) {
            releaseTimerSlowdown();
            return;
        }
        double forward = 0, strafe = 0;
        if (!McCompat.hasOpenScreen(mc) && mc.options != null) {
            forward = (mc.options.forwardKey.isPressed() ? 1 : 0) - (mc.options.backKey.isPressed() ? 1 : 0);
            strafe = (mc.options.leftKey.isPressed() ? 1 : 0) - (mc.options.rightKey.isPressed() ? 1 : 0);
        }
        double yaw = Math.toRadians(player.getYaw());
        Vec3d heading = new Vec3d(strafe * Math.cos(yaw) - forward * Math.sin(yaw), 0,
                forward * Math.cos(yaw) + strafe * Math.sin(yaw));
        updateUnloadedChunkSlowdownForHeading(heading);
    }

    private void updateUnloadedChunkSlowdownForHeading(Vec3d heading) {
        if (!slowForUnloadedChunks.getValue() || phase != Phase.FLY) {
            releaseTimerSlowdown();
            return;
        }
        if (ChunkLoadAhead.hasUnloadedChunkAhead(mc.world, player.getEntityPos(), heading, chunkLookAhead.getValue())) {
            requestTimerSlowdown();
        } else {
            releaseTimerSlowdown();
        }
    }

    private void requestTimerSlowdown() {
        com.phantom.addon.christmasgift.util.GameTimer.set(UNLOADED_TIMER_SPEED);
        timerSlowing = true;
    }

    private void releaseTimerSlowdown() {
        if (!timerSlowing) return;
        timerSlowing = false;
        com.phantom.addon.christmasgift.util.GameTimer.reset();
    }

    private int nextSequence() {
        try (var prediction = ((ClientLevelAccessor) mc.world).tridentfly$getBlockStatePredictionHandler().incrementSequence()) {
            return prediction.getSequence();
        }
    }

    private int currentServerSlot() {
        if (trackedServerSlot >= 0) return trackedServerSlot;
        return player != null ? player.getInventory().getSelectedSlot() : -1;
    }

    private void sendOwn(Packet<?> packet) {
        ownPacket = true;
        try {
            mc.getNetworkHandler().sendPacket(packet);
        } finally {
            ownPacket = false;
        }
    }

    private void sendOffhandSwap() {
        sendOwn(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));
    }

    private void sendInventoryResync(int hotbarSlot) {
        if (hotbarSlot < 0 || hotbarSlot > 8 || player == null || mc.interactionManager == null || player.isSprinting()) return;
        if (player.currentScreenHandler != player.playerScreenHandler) return;
        ownPacket = true;
        try {
            player.playerScreenHandler.nextRevision();
            McCompat.swapSlot(mc.interactionManager, 0, 36 + hotbarSlot, hotbarSlot, player);
        } finally {
            ownPacket = false;
        }
    }

    private void select(int slot) {
        if (slot < 0 || slot > 8 || player == null || mc.interactionManager == null) return;
        player.getInventory().setSelectedSlot(slot);
        ((MultiPlayerGameModeInvoker) mc.interactionManager).christmasgift$ensureHasSentCarriedItem();
        if (currentServerSlot() != slot) {
            sendOwn(new UpdateSelectedSlotC2SPacket(slot));
        }
    }

    private static Vec3d sharedAim(Vec3d eye, BlockPos a, BlockPos b, Vec3d fallback) {
        Box boxA = new Box(a);
        Box boxB = new Box(b);
        double minX = Math.max(boxA.minX, boxB.minX);
        double maxX = Math.min(boxA.maxX, boxB.maxX);
        double minY = Math.max(boxA.minY, boxB.minY);
        double maxY = Math.min(boxA.maxY, boxB.maxY);
        double minZ = Math.max(boxA.minZ, boxB.minZ);
        double maxZ = Math.min(boxA.maxZ, boxB.maxZ);
        if (minX > maxX || minY > maxY || minZ > maxZ) return fallback;
        return new Vec3d(0.5 * (minX + maxX), Math.max(minY + 0.25, maxY - 0.22), 0.5 * (minZ + maxZ));
    }

    private static float[] lookAngles(Vec3d from, Vec3d to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horiz = Math.hypot(dx, dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
        return new float[]{yaw, MathHelper.clamp(pitch, -90.0f, 90.0f)};
    }

    private static PlayerActionC2SPacket releasePacket() {
        return new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, Direction.DOWN, 0);
    }

    private void releaseHold() {
        int srvSlot = currentServerSlot();
        if (shieldUsing && player != null && mc.player == player && mc.getNetworkHandler() != null
                && holdingHotbar && srvSlot >= 0 && srvSlot <= 8
                && player.getInventory().getStack(srvSlot).isOf(Items.SHIELD)) {
            sendOwn(releasePacket());
        }
        if (shieldUsing && player != null && mc.player == player) {
            player.clearActiveItem();
        }
        shieldUsing = false;
        holdingHotbar = false;
    }

    private void status(String text) {
        if (debug.getValue() && !text.equals(state)) {
            com.phantom.Phantom.LOGGER.info("[Disabler] {}", text);
        }
        state = text;
    }

    private void lose(String reason) {
        releaseTimerSlowdown();
        phase = Phase.LOST;
        exclusiveMovement = nativeMovement = false;
        hasExternalMove = false;
        externalMove = null;
        queuedStagePreBurst = null;
        queuedStagePostBurst = null;
        stopSteer();
        releaseHold();
        status(reason);
    }

    private void resetRunState() {
        releaseTimerSlowdown();
        if (restoreLook && player != null && mc.player == player) {
            ((EntityRotationAccessor) player).tridentfly$setXRotLast(player.getPitch() - 4.0f);
        }
        hasExternalMove = false;
        externalMove = null;
        queuedStagePreBurst = null;
        queuedStagePostBurst = null;
        stopSteer();
        releaseHold();
        phase = Phase.WAIT;
        player = null;
        anchor = Vec3d.ZERO;
        shieldSlot = tridentSlot = -1;
        frame = phaseStartFrame = shieldFrame = floatingTicks = 0;
        nativeMovement = sentMovement = exclusiveMovement = ownPacket = false;
        shieldUsing = restoreLook = waitSneakRelease = false;
        triggerPacketSent = releaseAfterFlightMovement = releaseOnNextTick = false;
        permittedMovement = null;
        padPos = waterPos = null;
        state = null;
    }
}
