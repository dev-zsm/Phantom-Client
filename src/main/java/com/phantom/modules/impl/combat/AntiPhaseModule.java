package com.phantom.modules.impl.combat;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.PlacementManager;
import com.phantom.manager.RotationRequest;
import com.phantom.mixin.client.ClientLevelAccessor;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.PacketLimiterModule;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.settings.Setting;
import com.phantom.util.render.RenderUtil;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AntiPhase: fills the target's own block space with scaffolding or a ladder (whatever you carry), so they
 * can't phase / clip into the block they stand in, and puts it back as soon as they break it.
 * <p>
 * Packet-safe: a delay between placements, a per-tick cap, the shared placement window of the PlacementManager
 * (9 places / 300 ms for every module together), the PacketLimiter budget, no swap fight with other modules,
 * and no resend of a spot until the server answered (or the ping-based timeout ran out).
 * The toggle key is the module's Bind row (or middle click in the GUI).
 */
public class AntiPhaseModule extends Module {
    private static final int SWAP_PRIORITY = 70;
    private static final int ROTATION_PRIORITY = 58;

    private final Setting<ItemMode> itemMode = mode("Item", ItemMode.AUTO).setPage("General");
    private final Setting<Positions> positions = mode("Positions", Positions.BOTH).setPage("General");
    private final Setting<Double> targetRange = num("TargetRange", 5.0, 1.0, 8.0).setPage("General");
    private final Setting<Integer> delay = num("Delay", 50, 0, 1000).setPage("General");
    private final Setting<Integer> blocksPerTick = num("BlocksPerTick", 2, 1, 4).setPage("General");
    private final Setting<Boolean> rotate = bool("Rotate", true).setPage("General");
    private final Setting<Boolean> swing = bool("Swing", true).setPage("General");
    private final Setting<Boolean> pauseEat = bool("PauseEat", true).setPage("General");
    private final Setting<Boolean> render = bool("Render", true).setPage("Render");
    private final Setting<Color> fillColor = color("FillColor", 130, 60, 220, 45).setPage("Render");
    private final Setting<Color> lineColor = color("LineColor", 130, 60, 220, 200).setPage("Render");

    /** Spots we sent a place for and are waiting on the server: pos -> send time. */
    private final Map<BlockPos, Long> pending = new ConcurrentHashMap<>();
    /** Spots currently held on the target (for render and instant re-place). */
    private final List<BlockPos> active = new ArrayList<>();
    private final PlacementManager.PlacementListener listener = this::onBlockUpdate;
    private long lastPlace;
    private PlayerEntity target;

    public AntiPhaseModule() {
        super("AntiPhase", "Places scaffolding / ladders in the target so it can't phase, and replaces them", Category.COMBAT);
    }

    @Override
    public void onEnable() {
        pending.clear();
        active.clear();
        lastPlace = 0L;
        Phantom.PLACEMENT_MANAGER.addListener(listener);
    }

    @Override
    public void onDisable() {
        Phantom.PLACEMENT_MANAGER.removeListener(listener);
        Phantom.ROTATION_MANAGER.cancel("AntiPhase");
        pending.clear();
        active.clear();
        target = null;
    }

    @Override
    public String getDisplayInfo() {
        return target == null ? null : target.getGameProfile().name();
    }

    // ------------------------------------------------------------------ loop
    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (nullCheck()) return;
        target = findTarget();
        active.clear();
        if (target == null) return;
        BlockPos feet = BlockPos.ofFloored(target.getX(), target.getY() + 0.2, target.getZ());
        if (positions.getValue() != Positions.HEAD) active.add(feet);
        if (positions.getValue() != Positions.FEET) active.add(feet.up());
        run();
    }

    /** Client-thread callback from the PlacementManager: one of our blocks got broken -> put it back now. */
    private void onBlockUpdate(BlockPos pos, boolean nowAir) {
        pending.remove(pos);
        if (nowAir && isEnabled() && !nullCheck() && target != null && active.contains(pos)) run();
    }

    private void run() {
        if (pauseEat.getValue() && mc.player.isUsingItem() && mc.player.getActiveHand() == Hand.MAIN_HAND) return;
        OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
        if (offhand != null && offhand.shouldDeferForEat()) return;
        long now = System.currentTimeMillis();
        long timeout = Math.max(delay.getValue(), Math.min(1000L, ping() * 2L + 100L));
        pending.entrySet().removeIf(e -> now - e.getValue() > timeout);

        int placed = 0;
        for (BlockPos pos : List.copyOf(active)) {
            if (placed >= blocksPerTick.getValue()) break;
            if (now - lastPlace < delay.getValue()) break;
            if (pending.containsKey(pos) || !needsBlock(pos)) continue;
            if (!packetBudgetOk()) break;
            if (place(pos)) {
                placed++;
                lastPlace = now;
            }
        }
    }

    private PlayerEntity findTarget() {
        TargetsModule targets = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
        double maxSq = targetRange.getValue() * targetRange.getValue();
        PlayerEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
            if (targets != null ? !targets.isValidPlayerTarget(player) : Phantom.FRIEND_MANAGER.isFriend(player)) continue;
            double sq = mc.player.squaredDistanceTo(player);
            if (sq <= maxSq && sq < bestSq) {
                bestSq = sq;
                best = player;
            }
        }
        return best;
    }

    private boolean needsBlock(BlockPos pos) {
        if (mc.world.isOutOfHeightLimit(pos)) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (!state.isReplaceable() || state.isOf(Blocks.SCAFFOLDING) || state.isOf(Blocks.LADDER)) return false;
        // never fill our own space
        return !mc.player.getBoundingBox().intersects(new Box(pos));
    }

    // ------------------------------------------------------------------ packet budget
    private boolean packetBudgetOk() {
        if (!Phantom.PLACEMENT_MANAGER.hasPlaceBudget()) return false;
        if (Phantom.SWAP_MANAGER.isBlockedByOther("AntiPhase", SWAP_PRIORITY)) return false;
        PacketLimiterModule limiter = Phantom.MODULE_MANAGER.getModuleByClass(PacketLimiterModule.class);
        // rotation + swap + place + swing + swap back
        return limiter == null || limiter.remaining() >= 5;
    }

    // ------------------------------------------------------------------ placing
    private boolean place(BlockPos pos) {
        Hand hand = null;
        int slot = -1;
        Item item = null;
        for (Item candidate : itemsToTry()) {
            if (mc.player.getOffHandStack().isOf(candidate)) {
                hand = Hand.OFF_HAND;
                item = candidate;
                break;
            }
            int s = hotbarSlot(candidate);
            if (s != -1) {
                hand = Hand.MAIN_HAND;
                slot = s;
                item = candidate;
                break;
            }
        }
        if (item == null) return false;

        BlockHitResult hit = item == Items.LADDER ? ladderHit(pos) : scaffoldingHit(pos);
        if (hit == null) return false;
        if (mc.player.getEyePos().squaredDistanceTo(hit.getPos()) > 4.5 * 4.5) return false;

        if (rotate.getValue()) {
            float[] angles = rotationsTo(hit.getPos());
            Phantom.ROTATION_MANAGER.submit(new RotationRequest("AntiPhase", ROTATION_PRIORITY, angles[0], angles[1], RotationRequest.Mode.SILENT));
        }
        int serverSlot = Phantom.SWAP_MANAGER.serverSlot();
        boolean swap = hand == Hand.MAIN_HAND && slot != serverSlot;
        if (swap) mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        try (PendingUpdateManager sequence = ((ClientLevelAccessor) mc.world).phantom$getBlockStatePredictionHandler().incrementSequence()) {
            mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(hand, hit, sequence.getSequence()));
        }
        if (swing.getValue()) mc.player.swingHand(hand);
        else mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(hand));
        if (swap) mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(serverSlot));

        pending.put(pos, System.currentTimeMillis());
        Phantom.PLACEMENT_MANAGER.notePlacement(pos);
        return true;
    }

    private Item[] itemsToTry() {
        return switch (itemMode.getValue()) {
            case SCAFFOLDING -> new Item[]{Items.SCAFFOLDING};
            case LADDER -> new Item[]{Items.LADDER};
            case AUTO -> new Item[]{Items.SCAFFOLDING, Items.LADDER};
        };
    }

    private static int hotbarSlot(Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getStack(i).isOf(item)) return i;
        }
        return -1;
    }

    /** Scaffolding: click the top of the block under it (the feet scaffold for the head spot), else any solid side. */
    private BlockHitResult scaffoldingHit(BlockPos pos) {
        BlockPos below = pos.down();
        BlockState belowState = mc.world.getBlockState(below);
        if (!belowState.isAir() && !belowState.isReplaceable()) {
            return new BlockHitResult(Vec3d.ofCenter(below).add(0.0, 0.5, 0.0), Direction.UP, below, false);
        }
        Vec3d eye = mc.player.getEyePos();
        BlockHitResult best = null;
        double bestSq = Double.MAX_VALUE;
        for (Direction dir : Direction.values()) {
            BlockPos neighbour = pos.offset(dir);
            if (!mc.world.getBlockState(neighbour).isSideSolidFullSquare(mc.world, neighbour, dir.getOpposite())) continue;
            Vec3d face = Vec3d.ofCenter(pos).offset(dir, 0.5);
            double sq = eye.squaredDistanceTo(face);
            if (sq < bestSq) {
                bestSq = sq;
                best = new BlockHitResult(face, dir.getOpposite(), neighbour, false);
            }
        }
        return best;
    }

    /**
     * Ladder: needs a solid wall beside the spot. Picks the closest wall whose ladder slab doesn't touch the
     * target's hitbox (the server refuses a ladder inside a player).
     */
    private BlockHitResult ladderHit(BlockPos pos) {
        Vec3d eye = mc.player.getEyePos();
        Box targetBox = target != null ? target.getBoundingBox() : null;
        BlockHitResult best = null;
        double bestSq = Double.MAX_VALUE;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos wall = pos.offset(dir);
            if (!mc.world.getBlockState(wall).isSideSolidFullSquare(mc.world, wall, dir.getOpposite())) continue;
            if (targetBox != null && targetBox.intersects(ladderBox(pos, dir))) continue;
            Vec3d face = Vec3d.ofCenter(pos).offset(dir, 0.5);
            double sq = eye.squaredDistanceTo(face);
            if (sq < bestSq) {
                bestSq = sq;
                best = new BlockHitResult(face, dir.getOpposite(), wall, false);
            }
        }
        return best;
    }

    /** The 3/16 thick ladder shape against the wall on side {@code wall}. */
    private static Box ladderBox(BlockPos pos, Direction wall) {
        double t = 3.0 / 16.0;
        double x0 = pos.getX(), y0 = pos.getY(), z0 = pos.getZ();
        return switch (wall) {
            case NORTH -> new Box(x0, y0, z0, x0 + 1, y0 + 1, z0 + t);
            case SOUTH -> new Box(x0, y0, z0 + 1 - t, x0 + 1, y0 + 1, z0 + 1);
            case WEST -> new Box(x0, y0, z0, x0 + t, y0 + 1, z0 + 1);
            default -> new Box(x0 + 1 - t, y0, z0, x0 + 1, y0 + 1, z0 + 1);
        };
    }

    private static float[] rotationsTo(Vec3d to) {
        Vec3d from = mc.player.getEyePos();
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90.0f, 90.0f)};
    }

    private static int ping() {
        if (mc.getNetworkHandler() == null) return 0;
        PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
        return entry == null ? 0 : entry.getLatency();
    }

    // ------------------------------------------------------------------ render
    @Override
    public void onRender3D(Render3DEvent event) {
        if (!render.getValue() || target == null) return;
        Color fill = Phantom.COLOR_MANAGER.getAccentOrCustom(fillColor);
        Color line = Phantom.COLOR_MANAGER.getAccentOrCustom(lineColor);
        for (BlockPos pos : List.copyOf(active)) {
            RenderUtil.drawBoxFilled(event.getMatrix(), pos, fill);
            RenderUtil.drawBox(event.getMatrix(), pos, line, 1.5f);
        }
    }

    public enum ItemMode { AUTO, SCAFFOLDING, LADDER }

    public enum Positions { FEET, HEAD, BOTH }
}
