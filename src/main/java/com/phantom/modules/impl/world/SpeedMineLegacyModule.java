package com.phantom.modules.impl.world;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.network.AttackBlockEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.RotationRequest;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.InteractionUtil;
import com.phantom.util.MathUtil;
import com.phantom.util.render.RenderUtil;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.awt.Color;

/**
 * SpeedMine Legacy: the SpeedMine of the Keskinsware (Nami) client, ported to Phantom.
 *
 * Packet mining with progress tracking, instant remine of the same block, optional double mine
 * (the first block keeps going while you start the next one) and several swap modes.
 * Left clicking a block is intercepted: vanilla breaking is cancelled and this module mines instead.
 *
 * Not ported: the glass place hook (it belongs to Nami's AutoMine) and the AutoTotem check.
 * Disable the regular SpeedMine before using this one (it does it for you when enabled).
 */
public class SpeedMineLegacyModule extends Module {
    public enum Rotate { Normal, Hold, None }
    public enum Swap { None, Normal, Silent121, Silent }
    public enum Mode121 { Offhand, Both }

    private final Setting<Double> range = this.num("Range", 4.5, 2.0, 7.0);
    private final Setting<Double> speed = this.num("Speed", 1.0, 0.7, 1.0);
    private final Setting<Swap> swap = this.mode("Swap", Swap.Normal);
    private final Setting<Rotate> rotate = this.mode("Rotate", Rotate.Normal);
    private final Setting<Boolean> grim = this.bool("Grim", false);
    private final Setting<Boolean> doubleMine = this.bool("DoubleMine", false);
    private final Setting<Boolean> instant = this.bool("Instant", true);
    private final Setting<Integer> instantDelay = this.num("InstantDelay", 0, 0, 1000);
    private final Setting<Boolean> simulate = this.bool("Simulate", true);
    private final Setting<Boolean> swing = this.bool("Swing", true);
    private final Setting<Mode121> mode121 = this.mode("1.21", Mode121.Offhand);

    private static final String ROTATION_ID = "SpeedMineLegacy";

    private BlockBreakingTask currentTask;
    private BlockBreakingTask doubleMineTask;
    private long instantRemineTime;
    private long instantRemineResetTime;
    /** Slot to go back to after the double mine swap, -1 when nothing to restore. */
    private int restoreSlot = -1;

    public SpeedMineLegacyModule() {
        super("SpeedMineLegacy", "The SpeedMine of Keskinsware: packet mining, instant remine and double mine.", Module.Category.WORLD);
        this.instantDelay.setVisibility(v -> this.instant.getValue());
    }

    @Override
    public void onEnable() {
        // the two SpeedMines would fight over every block
        SpeedMineModule other = Phantom.MODULE_MANAGER.getModule(SpeedMineModule.class);
        if (other != null && other.isEnabled()) other.disable();

        currentTask = null;
        doubleMineTask = null;
        restoreSlot = -1;
    }

    @Override
    public void onDisable() {
        if (!nullCheck() && currentTask != null && currentTask.isStarted()) {
            abortMining(currentTask);
        }
        currentTask = null;
        doubleMineTask = null;
        restoreSlot = -1;
        Phantom.ROTATION_MANAGER.cancel(ROTATION_ID);
    }

    @Override
    public String getDisplayInfo() {
        if (currentTask == null) return doubleMineTask != null ? "+1" : null;
        String extra = doubleMineTask != null ? " +1" : "";
        if (currentTask.isInstantRemine()) return "rebreak" + extra;
        return (int) (MathHelper.clamp(currentTask.getProgress() / currentTask.getTargetSpeed(), 0.0f, 1.0f) * 100.0f) + "%" + extra;
    }

    // ----------------------------------------------------------------- events

    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (nullCheck()) return;

        if (currentTask != null) handleMiningTick(currentTask);
        if (doubleMineTask != null) handleDoubleMine(doubleMineTask);
    }

    @Subscribe
    private void onAttackBlock(AttackBlockEvent event) {
        if (nullCheck() || mc.player.isCreative()) return;

        event.cancel(); // vanilla breaking never runs: this module mines instead

        BlockPos pos = event.getPos();
        BlockState state = event.getState();
        if (state.isAir() || state.getHardness(mc.world, pos) == -1.0f) return;

        if (doubleMineTask != null && doubleMineTask.getBlockPos().equals(pos)) return;

        if (swing.getValue()) mc.player.swingHand(Hand.MAIN_HAND);

        if (currentTask != null) {
            if (currentTask.getBlockPos().equals(pos)) {
                currentTask.setManual(true);
                return;
            }

            // the previous block keeps mining in the background (double mine)
            if (doubleMineTask == null) {
                doubleMineTask = new BlockBreakingTask(currentTask.getBlockPos(), currentTask.getFacing(), 1.0f);
                doubleMineTask.setProgress(currentTask.getProgress());
            }
            abortMining(currentTask);
        }

        currentTask = new BlockBreakingTask(pos, event.getDirection(), speed.getValue().floatValue());
        currentTask.setManual(true);
        instantRemineTime = System.currentTimeMillis();
        instantRemineResetTime = System.currentTimeMillis();
        startMining(currentTask);
    }

    @Subscribe
    private void onPacketReceive(PacketEvent.Receive event) {
        if (currentTask == null) return;

        if (event.getPacket() instanceof BlockUpdateS2CPacket blockPacket) {
            if (blockPacket.getPos().equals(currentTask.getBlockPos())) {
                currentTask.markBroken();
            }
        }
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        if (nullCheck()) return;

        if (currentTask != null) renderProgress(event, currentTask);
        if (doubleMine.getValue() && doubleMineTask != null) renderProgress(event, doubleMineTask);
    }

    private void renderProgress(Render3DEvent event, BlockBreakingTask task) {
        BlockPos pos = task.getBlockPos();
        if (mc.world.getBlockState(pos).isAir()) return;

        VoxelShape shape = task.isInstantRemine() ? VoxelShapes.fullCube() : task.getStartState().getOutlineShape(mc.world, pos);
        if (shape.isEmpty()) shape = VoxelShapes.fullCube();

        Box bb = shape.getBoundingBox();
        double cx = pos.getX() + (bb.minX + bb.maxX) / 2.0;
        double cy = pos.getY() + (bb.minY + bb.maxY) / 2.0;
        double cz = pos.getZ() + (bb.minZ + bb.maxZ) / 2.0;

        float delta = event.getDelta();
        float interpolated = task.getPreviousProgress() + (task.getProgress() - task.getPreviousProgress()) * delta;
        float scale = MathHelper.clamp(interpolated / task.getTargetSpeed(), 0.0f, 1.0f);

        double dx = (bb.maxX - bb.minX) / 2.0 * scale;
        double dy = (bb.maxY - bb.minY) / 2.0 * scale;
        double dz = (bb.maxZ - bb.minZ) / 2.0 * scale;
        Box box = new Box(cx - dx, cy - dy, cz - dz, cx + dx, cy + dy, cz + dz);

        // red -> green as the block gets closer to breaking
        float t = MathHelper.clamp((scale - 0.5f) * 2.0f, 0.0f, 1.0f);
        Color color = new Color((int) (200 * (1 - t)), (int) (200 * t), 0, 255);

        RenderUtil.drawBoxFilled(event.getMatrix(), box, new Color(color.getRed(), color.getGreen(), color.getBlue(), 50));
        RenderUtil.drawBox(event.getMatrix(), box, color, 1.5f);
    }

    // ----------------------------------------------------------------- mining

    private void handleMiningTick(BlockBreakingTask task) {
        Vec3d eye = mc.player.getEyePos();
        Box blockBox = new Box(task.getBlockPos());
        if (eye.distanceTo(clampClosest(eye, blockBox)) > range.getValue()) {
            doubleMineTask = null;
            return;
        }

        if (task.getBlockState().isAir()) {
            if (instant.getValue()) {
                task.markInstantRemine();
                task.setProgress(1.0f);
            } else {
                task.resetProgress();
            }
        }

        if (swing.getValue()) mc.player.swingHand(Hand.MAIN_HAND);

        if (rotate.getValue() == Rotate.Hold) {
            submitRotation(eye, blockBox);
        }

        float damageDelta = calculateBlockDamage(task.getStartState(), task.getBlockPos());
        if (task.incrementProgress(damageDelta) >= task.getTargetSpeed() || task.isInstantRemine()) {
            finishMining(task);
        }
    }

    private void handleDoubleMine(BlockBreakingTask task) {
        if (!doubleMine.getValue()) return;

        if (task.getDoublemineHoldTicks() >= 3) {
            doubleMineTask = null;
            if (restoreSlot != -1) setSelectedSlot(restoreSlot);
            restoreSlot = -1;
            return;
        }

        Vec3d eye = mc.player.getEyePos();
        Box blockBox = new Box(task.getBlockPos());
        if (eye.distanceTo(clampClosest(eye, blockBox)) > range.getValue()) {
            doubleMineTask = null;
            return;
        }

        if (task.getBlockState().isAir()) {
            doubleMineTask = null;
            return;
        }

        float damageDelta = calculateBlockDamage(task.getBlockState(), task.getBlockPos());
        if (task.incrementProgress(damageDelta) >= task.getTargetSpeed()) {
            if (mc.player.isUsingItem()) return;

            // hold the best tool for a few ticks: the server finishes the block by itself
            if (restoreSlot == -1) restoreSlot = mc.player.getInventory().getSelectedSlot();
            setSelectedSlot(getSlot(task.getStartState(), task.getBlockPos()));
            task.setDoublemineHoldTicks(task.getDoublemineHoldTicks() + 1);
        }
    }

    private void startMining(BlockBreakingTask task) {
        if (task.getBlockState().isAir()) return;

        if (swap.getValue() == Swap.Normal) {
            setSelectedSlot(getSlot(task.getStartState(), task.getBlockPos()));
        }
        if (grim.getValue()) sendAction(Action.STOP_DESTROY_BLOCK, task);
        sendAction(Action.START_DESTROY_BLOCK, task);
        sendAction(Action.ABORT_DESTROY_BLOCK, task);
        task.markStarted();
    }

    private void abortMining(BlockBreakingTask task) {
        if (!task.isStarted() || task.getBlockState().isAir() || task.isInstantRemine() || task.getProgress() >= 1.0f) return;

        if (grim.getValue()) sendAction(Action.STOP_DESTROY_BLOCK, task);
        if (swing.getValue()) mc.player.swingHand(Hand.MAIN_HAND);
        sendAction(Action.ABORT_DESTROY_BLOCK, task);
    }

    private void finishMining(BlockBreakingTask task) {
        if (!task.isStarted()) return;

        if (mc.player.isUsingItem()) {
            // on 1.21 servers you can eat in the offhand and mine at the same time
            if (mode121.getValue() == Mode121.Offhand && mc.player.getActiveHand() != Hand.OFF_HAND) return;
        }

        if (task.getBrokenCount() != task.getLastBrokenCount()) instantRemineResetTime = System.currentTimeMillis();

        if (task.isInstantRemine() && System.currentTimeMillis() - instantRemineTime < instantDelay.getValue()) return;
        if (task.isInstantRemine() && task.getBlockState().isAir() && System.currentTimeMillis() - instantRemineResetTime >= 250) return;

        Vec3d eye = mc.player.getEyePos();
        Box blockBox = new Box(task.getBlockPos());

        if (rotate.getValue() == Rotate.Normal) {
            submitRotation(eye, blockBox);
            if (!Phantom.ROTATION_MANAGER.isCompleted(ROTATION_ID)) return;
        }

        boolean silent = swap.getValue() == Swap.Silent121 || swap.getValue() == Swap.Silent;
        int previous = mc.player.getInventory().getSelectedSlot();
        int slot = previous;
        boolean swappedByPacket = false;

        if (silent) {
            slot = getSlot(task.getStartState(), task.getBlockPos());
            if (slot != previous) {
                // Silent121 only hides the swap once the block has been broken 3+ times (instant remine),
                // before that the slot really changes, like Nami does
                boolean hidden = swap.getValue() == Swap.Silent
                        || (task.isInstantRemine() && task.getBrokenCount() >= 3);
                if (hidden) {
                    mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
                    swappedByPacket = true;
                } else {
                    setSelectedSlot(slot);
                }
            }
        }

        if (grim.getValue()) sendAction(Action.STOP_DESTROY_BLOCK, task);
        if (swing.getValue()) mc.player.swingHand(Hand.MAIN_HAND);
        sendAction(Action.STOP_DESTROY_BLOCK, task);

        if (swappedByPacket) {
            mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(previous));
        }

        if (simulate.getValue()) mc.world.breakBlock(task.getBlockPos(), false, mc.player, 512);

        task.markLastBroken();
        if (task.isInstantRemine()) instantRemineTime = System.currentTimeMillis();
    }

    // ---------------------------------------------------------------- helpers

    private void submitRotation(Vec3d eye, Box blockBox) {
        Vec3d aim = clampClosest(eye, blockBox);
        float[] angles = MathUtil.calcAngle(eye, aim);
        Phantom.ROTATION_MANAGER.submit(new RotationRequest(ROTATION_ID, 50, angles[0], angles[1], RotationRequest.Mode.SILENT));
    }

    private void sendAction(Action action, BlockBreakingTask task) {
        if (mc.getNetworkHandler() == null) return;
        mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(action, task.getBlockPos(), task.getFacing()));
    }

    private void setSelectedSlot(int slot) {
        if (slot < 0 || slot > 8) return;
        mc.player.getInventory().setSelectedSlot(slot);
    }

    private static Vec3d clampClosest(Vec3d point, Box box) {
        return new Vec3d(
                MathHelper.clamp(point.x, box.minX, box.maxX),
                MathHelper.clamp(point.y, box.minY, box.maxY),
                MathHelper.clamp(point.z, box.minZ, box.maxZ));
    }

    /** Break progress added per tick: Phantom's vanilla break delta with the tool that will be used. */
    private float calculateBlockDamage(BlockState state, BlockPos pos) {
        if (state.getHardness(mc.world, pos) == -1.0f) return 0.0f;

        ItemStack tool = mc.player.getMainHandStack();
        if (swap.getValue() == Swap.Silent121 || swap.getValue() == Swap.Silent) {
            tool = mc.player.getInventory().getStack(getSlot(state, pos));
        }
        return (float) InteractionUtil.getBreakDelta(tool, state, pos);
    }

    /** The hotbar slot that breaks the block the fastest (the selected one when nothing is better). */
    private int getSlot(BlockState state, BlockPos pos) {
        int bestSlot = mc.player.getInventory().getSelectedSlot();
        double bestDelta = InteractionUtil.getBreakDelta(mc.player.getInventory().getStack(bestSlot), state, pos);

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            if (stack.isEmpty()) continue;

            double delta = InteractionUtil.getBreakDelta(stack, state, pos);
            if (delta > bestDelta) {
                bestDelta = delta;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    // ------------------------------------------------------------------- task

    public static class BlockBreakingTask {
        private final BlockPos blockPos;
        private final Direction facing;
        private final float targetSpeed;
        private BlockState startState;
        private float progress;
        private float previousProgress;
        private boolean instantRemine;
        private boolean started;
        private int brokenCount;
        private int lastBrokenCount = -1;
        private int doublemineHoldTicks;
        private boolean manual;

        public BlockBreakingTask(BlockPos pos, Direction face, float speed) {
            this.blockPos = pos;
            this.facing = face;
            this.targetSpeed = speed;
            this.startState = MinecraftClientHolder.world().getBlockState(pos);
        }

        public BlockPos getBlockPos() { return blockPos; }
        public Direction getFacing() { return facing; }
        public float getTargetSpeed() { return targetSpeed; }
        public BlockState getBlockState() { return MinecraftClientHolder.world().getBlockState(blockPos); }

        /** The state the block had when mining started (kept while the block is air, e.g. during a rebreak). */
        public BlockState getStartState() {
            BlockState current = getBlockState();
            if (!current.isAir() && current.getBlock() != startState.getBlock()) startState = current;
            return startState;
        }

        public boolean isStarted() { return started; }
        public void markStarted() { this.started = true; }
        public float getProgress() { return progress; }
        public float getPreviousProgress() { return previousProgress; }

        public float incrementProgress(float delta) {
            this.previousProgress = progress;
            return (progress += delta);
        }

        public void setProgress(float value) {
            this.previousProgress = progress;
            this.progress = value;
        }

        public void resetProgress() {
            this.progress = 0.0f;
            this.previousProgress = 0.0f;
            this.instantRemine = false;
        }

        public boolean isInstantRemine() { return instantRemine; }
        public void markInstantRemine() { this.instantRemine = true; }
        public int getBrokenCount() { return brokenCount; }
        public void markBroken() { brokenCount++; }
        public int getLastBrokenCount() { return lastBrokenCount; }
        public void markLastBroken() { lastBrokenCount = brokenCount; }
        public int getDoublemineHoldTicks() { return doublemineHoldTicks; }
        public void setDoublemineHoldTicks(int ticks) { doublemineHoldTicks = ticks; }
        public boolean isManual() { return manual; }
        public void setManual(boolean manual) { this.manual = manual; }
    }

    /** Small holder so the static task class can reach the world without an instance of the module. */
    private static final class MinecraftClientHolder {
        static net.minecraft.client.world.ClientWorld world() {
            return net.minecraft.client.MinecraftClient.getInstance().world;
        }
    }
}
