package com.phantom.modules.impl.player;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.RotationRequest;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.PacketLimiterModule;
import com.phantom.modules.impl.combat.OffhandModule;
import com.phantom.settings.Setting;
import com.phantom.util.PlaceUtil;
import com.phantom.util.render.RenderUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.BlockItem;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * AntiCrystal: puts crying obsidian (or a wooden button, setting Block) on top of every obsidian / bedrock block
 * around you, so nobody can place an end crystal there (a crystal needs air right above obsidian or bedrock; crying
 * obsidian is not a crystal base, and a button fills the spot).
 * <p>
 * Normal placing clicks a face of a solid neighbour you can see (the obsidian under the spot, usually). When no
 * neighbour face can be clicked from where you stand (the spot is "in the air" for you), AirPlace places it anyway
 * without clicking any face.
 */
public class AntiCrystalModule extends Module {
    private static final int ROTATION_PRIORITY = 50;

    /** What goes on top: crying obsidian, or any wooden button (oak, spruce, birch, ... the minecraft:wooden_buttons tag). */
    public enum Fill { CryingObsidian, WoodenButton }

    private final Setting<Fill> fill = mode("Block", Fill.CryingObsidian).setPage("Place");
    private final Setting<Double> range = num("Range", 5.0, 1.0, 10.0).setPage("Place");
    private final Setting<Boolean> obsidian = bool("Obsidian", true).setPage("Place");
    private final Setting<Boolean> bedrock = bool("Bedrock", true).setPage("Place");
    private final Setting<Boolean> airPlace = bool("AirPlace", false).setPage("Place");
    private final Setting<Integer> blocksPerTick = num("BlocksPerTick", 2, 1, 6).setPage("Place");
    private final Setting<Integer> delay = num("Delay", 50, 0, 1000).setPage("Place");
    private final Setting<Boolean> rotate = bool("Rotate", true).setPage("Place");
    private final Setting<Boolean> pauseEat = bool("PauseEat", true).setPage("Place");
    private final Setting<Boolean> render = bool("Render", true).setPage("Render");
    private final Setting<Color> fillColor = color("FillColor", 130, 60, 220, 35).setPage("Render");
    private final Setting<Color> lineColor = color("LineColor", 130, 60, 220, 180).setPage("Render");

    /** Spots still waiting for their crying obsidian (for the render). */
    private volatile List<BlockPos> todo = List.of();
    private long lastPlace;

    public AntiCrystalModule() {
        super("AntiCrystal", "Places crying obsidian or a wooden button on every obsidian and bedrock around you", Category.PLAYER);
        fillColor.setVisibility(v -> render.getValue());
        lineColor.setVisibility(v -> render.getValue());
    }

    @Override
    public void onToggle() {
        todo = List.of();
        lastPlace = 0L;
    }

    @Override
    public String getDisplayInfo() {
        return todo.isEmpty() ? null : String.valueOf(todo.size());
    }

    @Subscribe
    private void onTick(TickEvent event) {
        if (nullCheck()) return;
        todo = scan();
        if (todo.isEmpty()) return;
        if (pauseEat.getValue() && mc.player.isUsingItem() && mc.player.getActiveItem().contains(DataComponentTypes.CONSUMABLE)) return;
        OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
        if (offhand != null && offhand.shouldDeferForEat()) return;
        int slot = fillSlot();
        if (slot == -1) return;

        int placed = 0;
        for (BlockPos pos : todo) {
            if (placed >= blocksPerTick.getValue() || System.currentTimeMillis() - lastPlace < delay.getValue()) break;
            PacketLimiterModule limiter = Phantom.MODULE_MANAGER.getModuleByClass(PacketLimiterModule.class);
            if (limiter != null && limiter.remaining() < 6) break;

            Direction side = visibleSide(pos);
            if (side == null && !airPlace.getValue()) continue; // nothing to click from here, and no air place
            if (rotate.getValue()) {
                Vec3d hit = side != null ? Vec3d.ofCenter(pos).offset(side, 0.5) : Vec3d.ofCenter(pos);
                float[] angles = rotationsTo(hit);
                Phantom.ROTATION_MANAGER.submit(new RotationRequest("AntiCrystal", ROTATION_PRIORITY, angles[0], angles[1], RotationRequest.Mode.SILENT));
            }
            boolean ok = side != null
                    ? Phantom.PLACEMENT_MANAGER.placeDirect(pos, side, slot)
                    : Phantom.PLACEMENT_MANAGER.placeAir(pos, slot);
            if (ok) {
                placed++;
                lastPlace = System.currentTimeMillis();
            } else if (!Phantom.PLACEMENT_MANAGER.hasPlaceBudget()) {
                break;
            }
        }
    }

    /** Free spots right above obsidian / bedrock within Range, nearest first. */
    private List<BlockPos> scan() {
        Vec3d eye = mc.player.getEyePos();
        double reach = range.getValue();
        int r = MathHelper.ceil(reach) + 1;
        BlockPos center = BlockPos.ofFloored(eye);
        List<BlockPos> out = new ArrayList<>();
        BlockPos.Mutable base = new BlockPos.Mutable();
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    base.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                    if (!isBase(mc.world.getBlockState(base).getBlock())) continue;
                    BlockPos spot = base.up();
                    if (eye.squaredDistanceTo(Vec3d.ofCenter(spot)) > reach * reach) continue;
                    BlockState state = mc.world.getBlockState(spot);
                    if (!state.isReplaceable() || !PlaceUtil.canPlace(spot)) continue;
                    out.add(spot);
                }
            }
        }
        out.sort(Comparator.comparingDouble(p -> eye.squaredDistanceTo(Vec3d.ofCenter(p))));
        return out;
    }

    private boolean isBase(Block block) {
        return block == Blocks.OBSIDIAN && obsidian.getValue() || block == Blocks.BEDROCK && bedrock.getValue();
    }

    /** A solid neighbour whose face toward the spot you can actually see (the obsidian under it first). */
    private static Direction visibleSide(BlockPos pos) {
        Vec3d eye = mc.player.getEyePos();
        Direction best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction side : Direction.values()) {
            BlockState neighbour = mc.world.getBlockState(pos.offset(side));
            if (neighbour.isAir() || !neighbour.getFluidState().isEmpty() || neighbour.isReplaceable()) continue;
            Vec3d hit = Vec3d.ofCenter(pos).offset(side, 0.5);
            // the clicked face looks toward the spot (-side): you must be on that side of its plane
            Vec3d toEye = eye.subtract(hit);
            double facing = -(toEye.x * side.getOffsetX() + toEye.y * side.getOffsetY() + toEye.z * side.getOffsetZ());
            if (facing <= 0.01) continue;
            double distance = eye.squaredDistanceTo(hit) - (side == Direction.DOWN ? 0.25 : 0.0);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = side;
            }
        }
        return best;
    }

    /** Hotbar slot of the chosen block: crying obsidian, or any wooden button (stone / blackstone buttons are not used). */
    private int fillSlot() {
        for (int i = 0; i < 9; i++) {
            if (!(mc.player.getInventory().getStack(i).getItem() instanceof BlockItem item)) continue;
            Block block = item.getBlock();
            boolean match = fill.getValue() == Fill.CryingObsidian
                    ? block == Blocks.CRYING_OBSIDIAN
                    : block.getDefaultState().isIn(BlockTags.WOODEN_BUTTONS);
            if (match) return i;
        }
        return -1;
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

    @Override
    public void onRender3D(Render3DEvent event) {
        if (!render.getValue() || nullCheck()) return;
        Color fill = Phantom.COLOR_MANAGER.getAccentOrCustom(fillColor);
        Color line = Phantom.COLOR_MANAGER.getAccentOrCustom(lineColor);
        for (BlockPos pos : todo) {
            RenderUtil.drawBoxFilled(event.getMatrix(), pos, fill);
            RenderUtil.drawBox(event.getMatrix(), pos, line, 1.0f);
        }
    }
}
