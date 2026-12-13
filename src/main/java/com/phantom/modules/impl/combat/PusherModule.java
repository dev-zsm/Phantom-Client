package com.phantom.modules.impl.combat;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.RotationRequest;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.settings.Setting;
import com.phantom.util.MathUtil;
import com.phantom.util.PlaceUtil;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.inventory.ResultType;
import com.phantom.util.models.Timer;
import com.phantom.util.render.RenderUtil;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.Blocks;
import net.minecraft.block.FacingBlock;
import net.minecraft.block.PistonBlock;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;

/**
 * Pusher (ported from Mio): places a piston next to the enemy's head facing them, then powers it with a
 * redstone block (or torch) so the piston head pushes them out of their hole.
 */
public class PusherModule extends Module {
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final Setting<Float> range = num("Range", 5.0f, 1.0f, 6.0f);
    private final Setting<Integer> delay = num("Delay", 50, 0, 1000);
    private final Setting<Boolean> strictDirection = bool("StrictDirection", false);
    private final Setting<Boolean> rotate = bool("Rotate", true);
    private final Setting<Boolean> raytrace = bool("Raytrace", false);
    private final Setting<Boolean> autoDisable = bool("AutoDisable", true);
    private final Setting<Boolean> targeting = bool("Targeting", true).setPage("Targets");
    private final Setting<Boolean> ignoreNaked = bool("IgnoreNaked", true).setPage("Targets");
    private final Setting<Boolean> onlySafe = bool("OnlySafe", false).setPage("Targets");
    private final Setting<Boolean> onlyHole = bool("OnlyHole", false).setPage("Targets");
    private final Setting<Boolean> render = bool("Render", true).setPage("Render");
    private final Setting<Color> fill = color("Fill", 122, 184, 245, 60).setPage("Render");
    private final Setting<Color> outline = color("Outline", 122, 184, 245, 200).setPage("Render");
    private final Setting<Float> lineWidth = num("LineWidth", 1.5f, 0.5f, 5.0f).setPage("Render");
    private final Setting<Boolean> fade = bool("Fade", true).setPage("Render");
    private final Setting<Float> fadeTime = num("FadeTime", 0.45f, 0.05f, 2.0f).setPage("Render");

    private final Timer timer = new Timer();
    private final Map<BlockPos, Long> renders = new HashMap<>();
    private PlayerEntity target;
    private boolean placedRedstone;

    public PusherModule() {
        super("Pusher", "Pushes your enemies out of their holes.", Category.COMBAT);
        fill.setVisibility(v -> render.getValue());
        outline.setVisibility(v -> render.getValue());
        lineWidth.setVisibility(v -> render.getValue());
        fade.setVisibility(v -> render.getValue());
        fadeTime.setVisibility(v -> render.getValue() && fade.getValue());
    }

    @Override
    public void onDisable() {
        target = null;
        renders.clear();
    }

    @Override
    public String getDisplayInfo() {
        return target != null ? target.getGameProfile().name() : null;
    }

    @Subscribe
    private void onTick(TickEvent event) {
        if (nullCheck() || mc.player.isDead()) return;
        // never while eating / drinking: acting during item use flags on 2b2t
        if (mc.player.isUsingItem()) return;

        target = findTarget();
        if (target == null) return;

        if (autoDisable.getValue() && BlockPos.stream(target.getBoundingBox()).anyMatch(pos -> {
            BlockState state = mc.world.getBlockState(pos);
            return state.isOf(Blocks.PISTON_HEAD) || state.isOf(Blocks.PISTON);
        })) {
            disable();
            return;
        }

        if (!timer.passedMs(delay.getValue())) return;
        placedRedstone = false;
        timer.reset();
        placeRedstone();
        placePiston();
    }

    /** Powers a piston that already faces the target. */
    private void placeRedstone() {
        int slot = slotOf(Items.REDSTONE_BLOCK);
        boolean torch = false;
        if (slot == -1) {
            slot = slotOf(Items.REDSTONE_TORCH);
            torch = true;
        }
        if (slot == -1) return;

        Placement spot = null;
        BlockPos head = target.getBlockPos().up();
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos pistonPos = head.offset(dir);
            BlockState state = mc.world.getBlockState(pistonPos);
            if (!(state.getBlock() instanceof PistonBlock) || isInvalid(pistonPos, dir)) continue;
            if (state.get(FacingBlock.FACING) != dir.getOpposite() || state.get(PistonBlock.EXTENDED)) continue;
            Placement found = findRedstoneSpot(torch, pistonPos, dir.getOpposite());
            if (found != null) spot = found;
        }
        if (spot == null) return;

        placedRedstone = true;
        if (rotate.getValue()) {
            float[] angles = MathUtil.calcAngle(mc.player.getEyePos(), faceCenter(spot.pos.offset(spot.side), spot.side.getOpposite()));
            Phantom.ROTATION_MANAGER.submit(new RotationRequest("Pusher", 75, angles[0], angles[1], RotationRequest.Mode.SILENT));
        }
        if (Phantom.PLACEMENT_MANAGER.placeDirect(spot.pos, spot.side, slot)) markRender(spot.pos);
    }

    /** Places a piston next to the target's head, facing the target. */
    private void placePiston() {
        if (placedRedstone) return;
        int slot = slotOf(Items.PISTON);
        if (slot == -1) slot = slotOf(Items.STICKY_PISTON);
        if (slot == -1) return;

        Placement spot = null;
        Direction pushDir = null;
        BlockPos head = target.getBlockPos().up();
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos pistonPos = head.offset(dir);
            if (isInvalid(pistonPos, dir)) continue;

            BlockState state = mc.world.getBlockState(pistonPos);
            if (state.getBlock() instanceof PistonBlock && state.get(FacingBlock.FACING) == dir.getOpposite()) {
                // a piston already faces the target: wait for the redstone instead of placing a second one
                spot = null;
                break;
            }
            if (!PlaceUtil.canPlace(pistonPos)) continue;
            Direction side = findPlaceSide(pistonPos, null);
            if (side != null) {
                spot = new Placement(pistonPos, side);
                pushDir = dir;
            }
        }
        if (spot == null) return;

        // a piston faces away from where the player looks, so look along dir to make it face the target
        float yaw = pushDir.getPositiveHorizontalDegrees();
        float pitch = 0.0f;
        if (rotate.getValue()) {
            float[] angles = MathUtil.calcAngle(mc.player.getEyePos(), faceCenter(spot.pos.offset(spot.side), spot.side.getOpposite()));
            pitch = MathHelper.clamp(angles[1], -40.0f, 40.0f);
        }
        Phantom.ROTATION_MANAGER.submit(new RotationRequest("Pusher", 75, yaw, pitch, RotationRequest.Mode.SILENT));
        // a higher-priority silent rotation won this tick: placing now would face the piston the wrong way
        if (Math.abs(MathHelper.wrapDegrees(Phantom.ROTATION_MANAGER.getServerYaw() - yaw)) > 1.0f) return;

        if (Phantom.PLACEMENT_MANAGER.placeDirect(spot.pos, spot.side, slot)) markRender(spot.pos);
    }

    private Placement findRedstoneSpot(boolean torch, BlockPos pistonPos, Direction pistonFacing) {
        Placement spot = null;
        for (Direction dir : Direction.values()) {
            BlockPos pos = pistonPos.offset(dir);
            if (mc.world.getBlockState(pos).isOf(Blocks.REDSTONE_BLOCK)) return null; // already powered
            if (dir == pistonFacing || !PlaceUtil.canPlace(pos)) continue; // never block the piston head
            Direction side = torch ? findPlaceSide(pos, dir.getOpposite()) : findPlaceSide(pos, null);
            if (side != null) spot = new Placement(pos, side);
        }
        return spot;
    }

    /** Direction from pos to the neighbour we click to place there, or null. */
    private Direction findPlaceSide(BlockPos pos, Direction exclude) {
        Vec3d eye = mc.player.getEyePos();
        Direction best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction dir : Direction.values()) {
            if (dir == exclude) continue;
            BlockPos neighbour = pos.offset(dir);
            if (!isClickable(neighbour)) continue;

            Direction face = dir.getOpposite();
            if (strictDirection.getValue() && !isFaceExposed(neighbour, face, eye)) continue;
            Vec3d hit = faceCenter(neighbour, face);
            if (raytrace.getValue() && !canSee(eye, hit, neighbour)) continue;

            double dist = eye.squaredDistanceTo(hit);
            if (dist < bestDist) {
                bestDist = dist;
                best = dir;
            }
        }
        return best;
    }

    /** Mio's range / push-room check: true when this piston spot can't push the target. */
    private boolean isInvalid(BlockPos pistonPos, Direction dir) {
        if (mc.player.getEyePos().distanceTo(pistonPos.toCenterPos()) > range.getValue()) return true;
        BlockPos destination = pistonPos.offset(dir.getOpposite(), 2);
        int surround = 0;
        for (Direction side : Direction.Type.HORIZONTAL) {
            if (isClickable(target.getBlockPos().offset(side))) surround++;
        }
        return surround > 2 && mc.world.getBlockState(destination.down()).isReplaceable()
                || !mc.world.getBlockState(destination).isReplaceable();
    }

    private PlayerEntity findTarget() {
        TargetsModule targets = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
        double maxDist = range.getValue() + 2.0;
        PlayerEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || player.isDead()) continue;
            if (targeting.getValue() ? targets != null && !targets.isValidPlayerTarget(player) : Phantom.FRIEND_MANAGER.isFriend(player)) continue;
            if (ignoreNaked.getValue() && isNaked(player)) continue;
            if (onlyHole.getValue() && !isInHole(player, false)) continue;
            if (onlySafe.getValue() && !isInHole(player, true)) continue;

            double dist = mc.player.squaredDistanceTo(player);
            if (dist <= maxDist * maxDist && dist < bestDist) {
                bestDist = dist;
                best = player;
            }
        }
        return best;
    }

    private static boolean isNaked(PlayerEntity player) {
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (!player.getEquippedStack(slot).isEmpty()) return false;
        }
        return true;
    }

    /** Four solid sides at the feet; safe = all of them blast proof (obsidian, bedrock...). */
    private boolean isInHole(PlayerEntity player, boolean blastProof) {
        BlockPos feet = player.getBlockPos();
        for (Direction side : Direction.Type.HORIZONTAL) {
            BlockState state = mc.world.getBlockState(feet.offset(side));
            if (blastProof ? state.getBlock().getBlastResistance() < 600.0f : !isClickable(feet.offset(side))) return false;
        }
        return true;
    }

    private boolean isClickable(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        return !state.isReplaceable() && state.getFluidState().isEmpty() && !(state.getBlock() instanceof BlockWithEntity);
    }

    private static boolean isFaceExposed(BlockPos pos, Direction face, Vec3d eye) {
        return switch (face) {
            case UP -> eye.y > pos.getY() + 1;
            case DOWN -> eye.y < pos.getY();
            case EAST -> eye.x > pos.getX() + 1;
            case WEST -> eye.x < pos.getX();
            case SOUTH -> eye.z > pos.getZ() + 1;
            case NORTH -> eye.z < pos.getZ();
        };
    }

    private boolean canSee(Vec3d eye, Vec3d hit, BlockPos neighbour) {
        BlockHitResult result = mc.world.raycast(new RaycastContext(eye, hit, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        return result.getType() == HitResult.Type.MISS || result.getBlockPos().equals(neighbour);
    }

    private static Vec3d faceCenter(BlockPos pos, Direction face) {
        return Vec3d.ofCenter(pos).offset(face, 0.5);
    }

    private int slotOf(Item item) {
        Result result = InventoryUtil.find(item, InventoryUtil.PLACE_SCOPE);
        return result.found() && result.type() != ResultType.OFFHAND ? result.slot() : -1;
    }

    private void markRender(BlockPos pos) {
        if (render.getValue()) renders.put(pos, System.currentTimeMillis());
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        if (!render.getValue() || renders.isEmpty()) return;
        long life = (long) (fadeTime.getValue() * 1000.0f);
        long now = System.currentTimeMillis();
        renders.entrySet().removeIf(entry -> now - entry.getValue() > life);
        for (Map.Entry<BlockPos, Long> entry : renders.entrySet()) {
            float alpha = fade.getValue() ? 1.0f - (now - entry.getValue()) / (float) life : 1.0f;
            Box box = new Box(entry.getKey());
            RenderUtil.drawBoxFilled(event.getMatrix(), box, scaleAlpha(fill.getValue(), alpha));
            RenderUtil.drawBox(event.getMatrix(), box, scaleAlpha(outline.getValue(), alpha), lineWidth.getValue());
        }
    }

    private static Color scaleAlpha(Color color, float factor) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), MathHelper.clamp((int) (color.getAlpha() * factor), 0, 255));
    }

    /** A block to place at pos by clicking pos.offset(side). */
    private record Placement(BlockPos pos, Direction side) {}
}
