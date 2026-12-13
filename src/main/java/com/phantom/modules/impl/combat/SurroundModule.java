package com.phantom.modules.impl.combat;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.PlacementManager;
import com.phantom.manager.RotationRequest;
import com.phantom.modules.Module;
import com.phantom.modules.impl.world.SpeedMineModule;
import com.phantom.settings.Setting;
import com.phantom.util.models.EasingAnimation;
import com.phantom.util.render.RenderUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Surround, ported from Hachimi 2.0 (Shoreline base): obsidian (then crying obsidian, then ender chests) around
 * your feet, extended to every block your hitbox touches, with Sequential timing that re-places the moment the
 * server says a block broke and can pre-place on explosions / crystal spawns.
 * Placements go through Phantom's PlacementManager (shared rate limit, silent swap).
 */
public class SurroundModule extends Module {
    private static final int ROTATION_PRIORITY = 100;
    private static final BlockState DEFAULT_OBSIDIAN_STATE = Blocks.OBSIDIAN.getDefaultState();
    private static final Block[] RESISTANT_BLOCKS = {Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.ENDER_CHEST};

    // BlockPlacerModule / CombatModule settings
    private final Setting<Boolean> multitaskConfig = bool("Multitask", false);
    private final Setting<Boolean> strictDirectionConfig = bool("StrictDirection", false);
    private final Setting<Boolean> rotateConfig = bool("Rotate", false);
    // SurroundModule settings
    private final Setting<Timing> timingConfig = mode("Timing", Timing.VANILLA);
    private final Setting<Boolean> prePlaceExplosionConfig = bool("PrePlace-Explosions", false);
    private final Setting<Boolean> prePlaceTickConfig = bool("PrePlace-Tick", false);
    private final Setting<Float> placeRangeConfig = num("PlaceRange", 4.0f, 0.0f, 6.0f);
    private final Setting<Boolean> attackConfig = bool("Attack", true);
    private final Setting<Boolean> extendConfig = bool("Extend", true);
    private final Setting<Boolean> headConfig = bool("CoverHead", false);
    private final Setting<Boolean> mineExtendConfig = bool("MineExtend", false);
    private final Setting<Boolean> supportConfig = bool("Support", false);
    private final Setting<Integer> shiftTicksConfig = num("ShiftTicks", 2, 1, 10);
    private final Setting<Float> shiftDelayConfig = num("ShiftDelay", 1.0f, 0.0f, 5.0f);
    private final Setting<Boolean> jumpDisableConfig = bool("AutoDisable", true);
    private final Setting<Boolean> renderConfig = bool("Render", false);
    private final Setting<Integer> fadeTimeConfig = num("Fade-Time", 250, 0, 1000);
    private final Setting<Color> fillColor = color("FillColor", 130, 60, 220, 40);
    private final Setting<Color> lineColor = color("LineColor", 130, 60, 220, 100);

    private int blocksPlaced;
    private List<BlockPos> surround = new CopyOnWriteArrayList<>();
    private List<BlockPos> placements = new CopyOnWriteArrayList<>();
    private final Map<BlockPos, Long> packets = new ConcurrentHashMap<>();
    private final Map<BlockPos, EasingAnimation> fadeList = new ConcurrentHashMap<>();
    /** Blocks other players are mining: pos -> {stage, time} (Hachimi's BlockManager). */
    private final Map<BlockPos, long[]> mines = new ConcurrentHashMap<>();
    private final PlacementManager.PlacementListener blockListener = this::onBlockUpdate;
    private double prevY;

    public SurroundModule() {
        super("Surround", "Surrounds feet with obsidian", Category.COMBAT);
        prePlaceExplosionConfig.setVisibility(v -> timingConfig.getValue() == Timing.SEQUENTIAL);
        prePlaceTickConfig.setVisibility(v -> timingConfig.getValue() == Timing.SEQUENTIAL);
        fadeTimeConfig.setVisibility(v -> renderConfig.getValue());
        fillColor.setVisibility(v -> renderConfig.getValue());
        lineColor.setVisibility(v -> renderConfig.getValue());
    }

    @Override
    public void onEnable() {
        if (mc.player != null) prevY = mc.player.getY();
        Phantom.PLACEMENT_MANAGER.addListener(blockListener);
    }

    @Override
    public void onDisable() {
        Phantom.PLACEMENT_MANAGER.removeListener(blockListener);
        surround.clear();
        placements.clear();
        packets.clear();
        fadeList.clear();
        mines.clear();
    }

    // ------------------------------------------------------------------ main loop (Hachimi PlayerTickEvent)
    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (nullCheck()) return;
        blocksPlaced = 0;
        if (jumpDisableConfig.getValue() && (mc.player.getY() - prevY > 0.5 || mc.player.fallDistance > 1.5f)) {
            disable();
            return;
        }
        if (!multitaskConfig.getValue() && mc.player.isUsingItem()) {
            surround.clear();
            placements.clear();
            return;
        }
        int slot = getResistantBlockSlot();
        if (slot == -1) {
            surround.clear();
            placements.clear();
            return;
        }
        long now = System.currentTimeMillis();
        mines.entrySet().removeIf(e -> now - e.getValue()[1] > 3000L);

        surround = new CopyOnWriteArrayList<>(getSurround(mc.player));
        if (surround.isEmpty()) return;
        if (attackConfig.getValue()) attackBlockingCrystals(surround);
        List<BlockPos> next = getPlacementsFromSurround(surround);
        if (next.isEmpty()) {
            placements = new CopyOnWriteArrayList<>();
            return;
        }
        if (supportConfig.getValue()) {
            for (BlockPos block : new ArrayList<>(next)) {
                if (block.getY() > mc.player.getBlockY() + 1.0 || getInteractDirection(block) != null) continue;
                next.add(block.down());
            }
        }
        next.sort(Comparator.comparingInt(BlockPos::getY));
        placements = new CopyOnWriteArrayList<>(next);
        while (blocksPlaced < shiftTicksConfig.getValue() && blocksPlaced < placements.size()) {
            placeBlock(placements.get(blocksPlaced), slot);
        }
    }

    // ------------------------------------------------------------------ Sequential timing
    /** Client thread: the server changed a block. A broken surround block is put back right away. */
    private void onBlockUpdate(BlockPos pos, boolean nowAir) {
        if (timingConfig.getValue() != Timing.SEQUENTIAL || nullCheck() || !surround.contains(pos)) return;
        BlockState state = mc.world.getBlockState(pos);
        if (state.isReplaceable() && mc.world.canPlace(DEFAULT_OBSIDIAN_STATE, pos, ShapeContext.absent())) {
            int slot = getResistantBlockSlot();
            if (slot != -1) placeBlock(pos, slot);
        } else if (isResistant(state.getBlock())) {
            packets.remove(pos);
        }
    }

    @Subscribe
    private void onPacketReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.world == null) return;
        if (event.getPacket() instanceof BundleS2CPacket bundle) {
            for (Packet<?> packet : bundle.getPackets()) handlePacket(packet);
        } else {
            handlePacket(event.getPacket());
        }
    }

    private void handlePacket(Packet<?> serverPacket) {
        if (serverPacket instanceof BlockBreakingProgressS2CPacket packet) {
            if (mc.player != null && packet.getEntityId() == mc.player.getId()) return;
            int stage = packet.getProgress();
            if (stage < 0 || stage > 9) mines.remove(packet.getPos());
            else mines.put(packet.getPos().toImmutable(), new long[]{stage, System.currentTimeMillis()});
            return;
        }
        if (timingConfig.getValue() != Timing.SEQUENTIAL || blocksPlaced > shiftTicksConfig.getValue() * 2) return;
        BlockPos prePlace = null;
        if (serverPacket instanceof ExplosionS2CPacket packet && prePlaceExplosionConfig.getValue()) {
            prePlace = BlockPos.ofFloored(packet.center());
        } else if (serverPacket instanceof EntitySpawnS2CPacket packet && packet.getEntityType() == EntityType.END_CRYSTAL
                && prePlaceTickConfig.getValue()) {
            prePlace = BlockPos.ofFloored(packet.getX(), packet.getY(), packet.getZ());
        }
        if (prePlace == null) return;
        BlockPos pos = prePlace;
        mc.execute(() -> {
            if (nullCheck() || !surround.contains(pos)) return;
            int slot = getResistantBlockSlot();
            if (slot != -1) placeBlock(pos, slot);
        });
    }

    // ------------------------------------------------------------------ placing
    private void placeBlock(BlockPos pos, int slot) {
        blocksPlaced++;
        Direction side = getInteractDirection(pos);
        if (rotateConfig.getValue() && side != null) {
            Vec3d hit = Vec3d.ofCenter(pos).offset(side, 0.5);
            float[] angles = rotationsTo(hit);
            Phantom.ROTATION_MANAGER.submit(new RotationRequest("Surround", ROTATION_PRIORITY, angles[0], angles[1], RotationRequest.Mode.SILENT));
        }
        if (Phantom.PLACEMENT_MANAGER.placeDirect(pos, side, slot)) {
            packets.put(pos, System.currentTimeMillis());
            if (renderConfig.getValue()) fadeList.put(pos, new EasingAnimation(true, fadeTimeConfig.getValue()));
        }
    }

    /**
     * The neighbour direction to click against (Hachimi getInteractDirectionInternal): a solid neighbour,
     * and with StrictDirection only a face we can actually see.
     */
    private Direction getInteractDirection(BlockPos pos) {
        Vec3d eye = mc.player.getEyePos();
        Direction best = null;
        double bestSq = Double.MAX_VALUE;
        for (Direction dir : Direction.values()) {
            BlockPos neighbour = pos.offset(dir);
            BlockState state = mc.world.getBlockState(neighbour);
            if (state.isAir() || state.isReplaceable() || !state.getFluidState().isEmpty()) continue;
            Vec3d face = Vec3d.ofCenter(pos).offset(dir, 0.5);
            if (strictDirectionConfig.getValue()) {
                // the clicked face points back toward pos: we must be on that side of its plane
                Vec3d toEye = eye.subtract(face);
                double facing = -(toEye.x * dir.getOffsetX() + toEye.y * dir.getOffsetY() + toEye.z * dir.getOffsetZ());
                if (facing <= 0.0) continue;
            }
            double sq = eye.squaredDistanceTo(face);
            if (sq < bestSq) {
                bestSq = sq;
                best = dir;
            }
        }
        return best;
    }

    public void attackBlockingCrystals(List<BlockPos> posList) {
        for (BlockPos pos : posList) {
            Entity crystal = mc.world.getOtherEntities(null, new Box(pos)).stream()
                    .filter(e -> e instanceof EndCrystalEntity).findFirst().orElse(null);
            if (crystal == null) continue;
            mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(crystal, mc.player.isSneaking()));
            mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
            return;
        }
    }

    public List<BlockPos> getPlacementsFromSurround(List<BlockPos> surround) {
        List<BlockPos> out = new ArrayList<>();
        double rangeSq = placeRangeConfig.getValue() * placeRangeConfig.getValue();
        for (BlockPos surroundPos : surround) {
            Long placed = packets.get(surroundPos);
            if (shiftDelayConfig.getValue() > 0.0f && placed != null
                    && System.currentTimeMillis() - placed < shiftDelayConfig.getValue() * 50.0f) continue;
            if (!mc.world.getBlockState(surroundPos).isReplaceable()) continue;
            if (mc.player.squaredDistanceTo(surroundPos.toCenterPos()) > rangeSq) continue;
            if (!mc.world.canPlace(DEFAULT_OBSIDIAN_STATE, surroundPos, ShapeContext.absent())) continue;
            out.add(surroundPos);
        }
        return out;
    }

    // ------------------------------------------------------------------ geometry
    public List<BlockPos> getSurround(PlayerEntity player) {
        List<BlockPos> surroundBlocks = getSurroundNoDown(player);
        List<BlockPos> playerBlocks = getPlayerBlocks(player);
        for (BlockPos playerPos : playerBlocks) {
            if (!playerPos.equals(player.getBlockPos())) surroundBlocks.add(playerPos.down());
        }
        if (mineExtendConfig.getValue()) {
            BlockPos ownMine = ownMiningBlock();
            for (BlockPos surroundPos : new ArrayList<>(surroundBlocks)) {
                if (!isPassed(surroundPos, 0.7f)) continue;
                for (Direction direction : Direction.values()) {
                    BlockPos blocker = surroundPos.offset(direction);
                    if (direction == Direction.DOWN || playerBlocks.contains(blocker) || blocker.equals(ownMine)) continue;
                    if (!surroundBlocks.contains(blocker)) surroundBlocks.add(blocker);
                }
            }
        }
        if (headConfig.getValue()) surroundBlocks.add(mc.player.getBlockPos().up(2));
        return surroundBlocks;
    }

    public List<BlockPos> getSurroundNoDown(PlayerEntity player) {
        List<BlockPos> surroundBlocks = new ArrayList<>();
        List<BlockPos> playerBlocks = getPlayerBlocks(player);
        for (BlockPos pos : playerBlocks) {
            for (Direction dir : Direction.Type.HORIZONTAL) {
                BlockPos side = pos.offset(dir);
                if (!surroundBlocks.contains(side) && !playerBlocks.contains(side)) surroundBlocks.add(side);
            }
        }
        return surroundBlocks;
    }

    public List<BlockPos> getPlayerBlocks(PlayerEntity entity) {
        BlockPos playerPos = new BlockPos(MathHelper.floor(entity.getX()), (int) Math.round(entity.getY()), MathHelper.floor(entity.getZ()));
        List<BlockPos> playerBlocks = new ArrayList<>();
        if (extendConfig.getValue()) {
            Box box = entity.getBoundingBox();
            for (int x = (int) Math.floor(box.minX); x < Math.ceil(box.maxX); x++) {
                for (int z = (int) Math.floor(box.minZ); z < Math.ceil(box.maxZ); z++) playerBlocks.add(new BlockPos(x, playerPos.getY(), z));
            }
        } else {
            playerBlocks.add(playerPos);
        }
        return playerBlocks;
    }

    /** Someone else's mining on this block is at least {@code progress} done. */
    private boolean isPassed(BlockPos pos, float progress) {
        long[] mine = mines.get(pos);
        return mine != null && (mine[0] + 1) / 10.0f >= progress;
    }

    private static BlockPos ownMiningBlock() {
        SpeedMineModule speedMine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
        return speedMine != null && speedMine.isEnabled() ? speedMine.getDelayedDestroyBlockPos() : null;
    }

    // ------------------------------------------------------------------ items
    /** Hotbar slot of obsidian, else crying obsidian, else an ender chest (Hachimi ObsidianPlacerModule). */
    private static int getResistantBlockSlot() {
        for (Block block : RESISTANT_BLOCKS) {
            for (int i = 0; i < 9; i++) {
                Item item = mc.player.getInventory().getStack(i).getItem();
                if (item instanceof BlockItem blockItem && blockItem.getBlock() == block) return i;
            }
        }
        return -1;
    }

    private static boolean isResistant(Block block) {
        return block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN || block == Blocks.ENDER_CHEST
                || block == Blocks.ANVIL || block == Blocks.ENCHANTING_TABLE || block == Blocks.BEACON;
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

    // ------------------------------------------------------------------ render
    @Override
    public void onRender3D(Render3DEvent event) {
        if (!renderConfig.getValue()) {
            fadeList.clear();
            return;
        }
        Color fill = Phantom.COLOR_MANAGER.getAccentOrCustom(fillColor);
        Color line = Phantom.COLOR_MANAGER.getAccentOrCustom(lineColor);
        for (Map.Entry<BlockPos, EasingAnimation> entry : fadeList.entrySet()) {
            entry.getValue().setState(false);
            double factor = entry.getValue().getFactor();
            RenderUtil.drawBoxFilled(event.getMatrix(), entry.getKey(), RenderUtil.withAlpha(fill, (int) (fill.getAlpha() * factor)));
            RenderUtil.drawBox(event.getMatrix(), entry.getKey(), RenderUtil.withAlpha(line, (int) (line.getAlpha() * factor)), 1.5f);
        }
        for (BlockPos pos : placements) fadeList.put(pos, new EasingAnimation(true, fadeTimeConfig.getValue()));
        fadeList.entrySet().removeIf(e -> e.getValue().getFactor() == 0.0);
    }

    public boolean isPlacing() {
        return !placements.isEmpty();
    }

    @Override
    public String getDisplayInfo() {
        return timingConfig.getValue() == Timing.SEQUENTIAL ? "Sequential" : "Vanilla";
    }

    public enum Timing { VANILLA, SEQUENTIAL }
}
