package com.phantom.modules.impl.combat;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.RotationRequest;
import com.phantom.manager.WaypointManager;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.PacketLimiterModule;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.settings.Setting;
import com.phantom.util.PlaceUtil;
import com.phantom.util.render.RenderUtil;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * LogoutTrap: when an enemy logs out, the exact spot of his log (his hitbox at the moment he left) gets
 * surrounded with obsidian so he is stuck when he logs back in, while still being crystal-able:
 * <ul>
 *   <li>feet level: obsidian on every side of his feet (the crystal bases),</li>
 *   <li>head level: left EMPTY on purpose, a crystal fits on top of every feet block, right next to his head,</li>
 *   <li>roof: one block above his head so he can't jump out over the feet ring,</li>
 *   <li>floor: under his feet so he can't drop out.</li>
 * </ul>
 * Blocks he breaks are put back while the trap is kept.
 */
public class LogoutTrapModule extends Module {
    private static final int ROTATION_PRIORITY = 55;
    private static final Block[] BLOCKS = {Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.ENDER_CHEST};

    private final Setting<Boolean> roof = bool("Roof", true).setPage("Trap");
    private final Setting<Boolean> floor = bool("Floor", true).setPage("Trap");
    /** Without a neighbour the roof is air-placed; Support puts one head block on the far side to lean it on (one crystal side less). */
    private final Setting<Boolean> roofSupport = bool("RoofSupport", false).setPage("Trap");
    private final Setting<Integer> delay = num("Delay", 50, 0, 1000).setPage("Place");
    private final Setting<Integer> blocksPerTick = num("BlocksPerTick", 2, 1, 6).setPage("Place");
    private final Setting<Double> range = num("Range", 5.0, 3.0, 6.0).setPage("Place");
    private final Setting<Boolean> rotate = bool("Rotate", true).setPage("Place");
    private final Setting<Boolean> pauseEat = bool("PauseEat", true).setPage("Place");
    private final Setting<Boolean> rebuild = bool("Rebuild", true).setPage("Place");
    private final Setting<Integer> keepMinutes = num("KeepMinutes", 10, 1, 60).setPage("Place");
    private final Setting<Boolean> render = bool("Render", true).setPage("Render");
    private final Setting<Boolean> renderCrystal = bool("CrystalSpots", true).setPage("Render");
    private final Setting<Color> fillColor = color("FillColor", 130, 60, 220, 35).setPage("Render");
    private final Setting<Color> lineColor = color("LineColor", 130, 60, 220, 180).setPage("Render");
    private final Setting<Color> crystalColor = color("CrystalColor", 255, 85, 85, 120).setPage("Render");

    /** One trap per logged-out player name. */
    private final Map<String, Trap> traps = new ConcurrentHashMap<>();
    private final List<Pending> pending = new CopyOnWriteArrayList<>();
    private long lastPlace;

    public LogoutTrapModule() {
        super("LogoutTrap", "Surrounds an enemy's logout spot with obsidian, head level left open so he can still be crystalled", Category.COMBAT);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            traps.clear();
            pending.clear();
        });
    }

    @Override
    public void onToggle() {
        traps.clear();
        pending.clear();
        lastPlace = 0L;
    }

    @Override
    public String getDisplayInfo() {
        return traps.isEmpty() ? null : String.valueOf(traps.size());
    }

    // ------------------------------------------------------------------ logout detection (same as LogoutSpots)
    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (mc.world == null || mc.player == null) return;
        if (event.getPacket() instanceof EntitiesDestroyS2CPacket packet) {
            // the log hitbox is read now, on the packet, before the entity is removed
            List<Pending> logs = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (int id : packet.getEntityIds()) {
                Entity entity = mc.world.getEntityById(id);
                if (entity instanceof PlayerEntity player && player != mc.player && player.deathTime <= 0 && player.getHealth() > 0.0f) {
                    logs.add(new Pending(player, player.getBoundingBox(), now));
                }
            }
            if (!logs.isEmpty()) mc.execute(() -> pending.addAll(logs));
        } else if (event.getPacket() instanceof PlayerListS2CPacket packet && !rebuild.getValue()) {
            // logged back in: without Rebuild the trap is done
            for (PlayerListS2CPacket.Entry entry : packet.getPlayerAdditionEntries()) {
                String name = entry.profile() == null ? "" : entry.profile().name();
                mc.execute(() -> traps.remove(name));
            }
        }
    }

    @Subscribe
    private void onTick(TickEvent event) {
        if (nullCheck()) return;
        for (Pending p : pending) {
            String name = p.player.getGameProfile().name();
            boolean inTab = mc.getNetworkHandler().getPlayerList().stream().anyMatch(e -> e.getProfile().name().equals(name));
            if (!inTab) {
                pending.remove(p);
                if (isEnemy(p.player)) traps.put(name, new Trap(p.box));
            } else if (System.currentTimeMillis() - p.time >= 300L) {
                pending.remove(p); // just walked out of render distance
            }
        }
        long now = System.currentTimeMillis();
        traps.values().removeIf(t -> now - t.created > keepMinutes.getValue() * 60_000L
                || !t.server.equals(WaypointManager.currentServer()) || !t.dimension.equals(WaypointManager.currentDimension()));
        if (traps.isEmpty()) return;
        build();
    }

    private static boolean isEnemy(PlayerEntity player) {
        TargetsModule targets = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
        return targets != null ? targets.isValidPlayerTarget(player) : !Phantom.FRIEND_MANAGER.isFriend(player);
    }

    // ------------------------------------------------------------------ building
    private void build() {
        if (pauseEat.getValue() && mc.player.isUsingItem() && mc.player.getActiveItem().contains(DataComponentTypes.CONSUMABLE)) return;
        OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
        if (offhand != null && offhand.shouldDeferForEat()) return;
        int slot = blockSlot();
        if (slot == -1) return;

        Vec3d eye = mc.player.getEyePos();
        double reach = range.getValue();
        List<BlockPos> todo = new ArrayList<>();
        for (Trap trap : traps.values()) {
            for (BlockPos pos : trap.blocks()) {
                if (eye.squaredDistanceTo(Vec3d.ofCenter(pos)) > reach * reach) continue;
                if (mc.world.getBlockState(pos).isReplaceable() && PlaceUtil.canPlace(pos)) todo.add(pos);
            }
        }
        // bottom-up (floor, feet ring, support, roof) so every block has something to lean on, nearest first
        todo.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingDouble(p -> eye.squaredDistanceTo(Vec3d.ofCenter(p))));

        int placed = 0;
        for (BlockPos pos : todo) {
            if (placed >= blocksPerTick.getValue() || System.currentTimeMillis() - lastPlace < delay.getValue()) break;
            PacketLimiterModule limiter = Phantom.MODULE_MANAGER.getModuleByClass(PacketLimiterModule.class);
            if (limiter != null && limiter.remaining() < 6) break;
            Direction side = Phantom.PLACEMENT_MANAGER.getPlaceSide(pos);
            if (rotate.getValue()) {
                Vec3d hit = side != null ? Vec3d.ofCenter(pos).offset(side, 0.5) : Vec3d.ofCenter(pos);
                float[] angles = rotationsTo(hit);
                Phantom.ROTATION_MANAGER.submit(new RotationRequest("LogoutTrap", ROTATION_PRIORITY, angles[0], angles[1], RotationRequest.Mode.SILENT));
            }
            if (Phantom.PLACEMENT_MANAGER.placeDirect(pos, side, slot)) {
                placed++;
                lastPlace = System.currentTimeMillis();
            } else if (!Phantom.PLACEMENT_MANAGER.hasPlaceBudget()) {
                break;
            }
        }
    }

    private static int blockSlot() {
        for (Block block : BLOCKS) {
            for (int i = 0; i < 9; i++) {
                Item item = mc.player.getInventory().getStack(i).getItem();
                if (item instanceof BlockItem blockItem && blockItem.getBlock() == block) return i;
            }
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

    private static boolean solid(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        return !state.isReplaceable() && state.getFluidState().isEmpty();
    }

    // ------------------------------------------------------------------ render
    @Override
    public void onRender3D(Render3DEvent event) {
        if (!render.getValue() || nullCheck()) return;
        Color fill = Phantom.COLOR_MANAGER.getAccentOrCustom(fillColor);
        Color line = Phantom.COLOR_MANAGER.getAccentOrCustom(lineColor);
        for (Trap trap : traps.values()) {
            for (BlockPos pos : trap.blocks()) {
                if (!mc.world.getBlockState(pos).isReplaceable()) continue;
                RenderUtil.drawBoxFilled(event.getMatrix(), pos, fill);
                RenderUtil.drawBox(event.getMatrix(), pos, line, 1.0f);
            }
            if (!renderCrystal.getValue()) continue;
            // a crystal can go on every feet block whose top is free: show where
            for (BlockPos base : trap.ring) {
                BlockPos spot = base.up();
                if (!solid(base) || !mc.world.getBlockState(spot).isAir()) continue;
                Box box = new Box(spot.getX() + 0.2, spot.getY(), spot.getZ() + 0.2, spot.getX() + 0.8, spot.getY() + 0.05, spot.getZ() + 0.8);
                RenderUtil.drawBox(event.getMatrix(), box, crystalColor.getValue(), 1.5f);
            }
        }
    }

    // ------------------------------------------------------------------ types
    private record Pending(PlayerEntity player, Box box, long time) {}

    /** The obsidian around one logout spot, built from the logged player's hitbox. */
    private final class Trap {
        private final long created = System.currentTimeMillis();
        private final String server = WaypointManager.currentServer();
        private final String dimension = WaypointManager.currentDimension();
        private final int x0, x1, z0, z1, feetY;
        /** Feet-level blocks around the hitbox: they lock him in and are the crystal bases. */
        private final List<BlockPos> ring = new ArrayList<>();

        private Trap(Box box) {
            // cells the hitbox stood in (1 to 4 columns when he logged on a block edge)
            x0 = PlaceUtil.minCell(box.minX);
            x1 = PlaceUtil.maxCell(box.maxX);
            z0 = PlaceUtil.minCell(box.minZ);
            z1 = PlaceUtil.maxCell(box.maxZ);
            feetY = MathHelper.floor(box.minY + 0.01);
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    for (Direction d : Direction.Type.HORIZONTAL) {
                        int nx = x + d.getOffsetX();
                        int nz = z + d.getOffsetZ();
                        if (nx < x0 || nx > x1 || nz < z0 || nz > z1) {
                            BlockPos pos = new BlockPos(nx, feetY, nz);
                            if (!ring.contains(pos)) ring.add(pos);
                        }
                    }
                }
            }
        }

        private boolean inside(BlockPos pos) {
            return pos.getX() >= x0 && pos.getX() <= x1 && pos.getZ() >= z0 && pos.getZ() <= z1;
        }

        /** Everything to place; head level stays open (crystal spots) except the optional roof support. */
        private Set<BlockPos> blocks() {
            Set<BlockPos> out = new LinkedHashSet<>();
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    if (floor.getValue()) out.add(new BlockPos(x, feetY - 1, z));
                }
            }
            out.addAll(ring);
            if (roof.getValue()) {
                List<BlockPos> roofs = new ArrayList<>();
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) roofs.add(new BlockPos(x, feetY + 2, z));
                }
                if (roofSupport.getValue() && roofs.stream().noneMatch(this::hasSupport)) {
                    // lean the roof on one head block, on the side away from us so the crystal sides face us
                    Vec3d me = mc.player.getEntityPos();
                    ring.stream().max(Comparator.comparingDouble(p -> me.squaredDistanceTo(Vec3d.ofCenter(p))))
                            .ifPresent(p -> out.add(p.up()));
                }
                out.addAll(roofs);
            }
            return out;
        }

        /** A roof block can be placed normally when something solid touches it (outside the head space). */
        private boolean hasSupport(BlockPos roofPos) {
            for (Direction d : Direction.values()) {
                BlockPos n = roofPos.offset(d);
                if (d == Direction.DOWN && inside(n)) continue; // the head space, empty
                if (solid(n)) return true;
            }
            return false;
        }
    }
}
